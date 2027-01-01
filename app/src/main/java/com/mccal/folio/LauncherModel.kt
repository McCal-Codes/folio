package com.mccal.folio

import android.app.Application
import android.content.ComponentName
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.BreakIterator
import java.text.Collator

data class AppEntry(
    val id: String,
    val label: String,
    val icon: Bitmap,
    val component: ComponentName = ComponentName.unflattenFromString(parseProfileAppId(id)?.component ?: id)
        ?: ComponentName("", ""),
    val user: UserHandle = Process.myUserHandle(),
    val userSerial: Long = 0,
    val profileLabel: String = "Personal",
    /** Not from the personal profile: a work profile or a clone. [kind] says which. */
    val isWork: Boolean = false,
    val available: Boolean = true,
    /** The name Android reports, kept so a custom name can be changed or cleared without reloading apps. */
    val systemLabel: String = label,
    val kind: ProfileKind = if (isWork) ProfileKind.WORK else ProfileKind.PERSONAL,
    /** The stock app this one is shown as while Screenshot Mode swaps it ([ScreenshotDisguise]), or null. */
    val iconFrom: AppEntry? = null,
) {
    val packageName: String get() = component.packageName
    /** A pinned shortcut (a website or app action someone added to Home) rather than an app. */
    val isShortcut: Boolean get() = component.className.startsWith(SHORTCUT_CLASS_PREFIX)
    val shortcutId: String? get() = component.className.takeIf { isShortcut }?.removePrefix(SHORTCUT_CLASS_PREFIX)
}

/** Pinned shortcuts live on Home as entries whose component names the owning app and "#shortcut:" plus the shortcut id. */
const val SHORTCUT_CLASS_PREFIX = "#shortcut:"

/** Custom names are capped so a renamed icon still reads as a label under it. */
const val MAX_APP_NAME = 40

/**
 * The first [max] characters of a name, cut where a reader would see a character rather than where the string
 * happens to have one. An emoji is two chars to Java and a family is eleven, so `take` alone can leave half of
 * one behind at the cap, which draws as a hollow box.
 *
 * The JDK's character breaks predate emoji joined with U+200D, so a cut inside a family lands between its people;
 * dropping a joiner left at the end turns that into the first of them standing alone, which at least reads.
 */
internal fun String.takeAppName(max: Int = MAX_APP_NAME): String {
    if (length <= max) return this
    val characters = BreakIterator.getCharacterInstance().also { it.setText(this) }
    // A cluster longer than the whole cap (sixty combining marks on one letter) has no break to fall back to, so
    // it is cut at the cap: a degenerate glyph stacked up the screen is worse than one cut mid-cluster.
    val end = characters.preceding(max + 1).takeIf { it > 0 }
        ?: characters.following(0).takeIf { it in 1..max } ?: minOf(max, length)
    return substring(0, end).trimEnd(JOINER)
}

/** Zero-width joiner: the thread between the people in a family emoji, and between the parts of many others. */
private const val JOINER = '\u200D'

/** Sets the custom name for [id]; a blank name clears it, so the app goes back to the name Android reports. */
fun editAppName(names: Map<String, String>, id: String, name: String): Map<String, String> {
    val trimmed = name.trim().takeAppName()
    return if (trimmed.isEmpty()) names - id else names + (id to trimmed)
}

/**
 * Custom names over the labels Android reports. Every screen reads [AppEntry.label], so renaming once here
 * covers Home, the dock, folders, the App Library and search.
 */
internal fun List<AppEntry>.withAppNames(names: Map<String, String>): List<AppEntry> {
    if (names.isEmpty() && none { it.label != it.systemLabel }) return this
    val collator = Collator.getInstance()
    return map { app -> (names[app.id] ?: app.systemLabel).let { if (it == app.label) app else app.copy(label = it) } }
        .sortedWith { a, b -> collator.compare(a.label, b.label) }
}

data class LauncherState(
    val apps: List<AppEntry> = emptyList(),
    val profiles: List<AppProfile> = emptyList(),
    val folders: List<FolderEntry> = emptyList(),
    val homeSlots: List<String?> = emptyList(),
    val leadingSlots: List<String?> = List(HOME_CELLS) { null },
    val editRevision: Int = 0,
    val canUndoEdit: Boolean = false,
    /** The dock's apps, one per slot: [MIN_DOCK_SLOTS] to [MAX_DOCK_SLOTS] of them, four until the person asks for more. */
    val dock: List<String?> = List(MIN_DOCK_SLOTS) { null },
    val widgetPlacements: List<WidgetPlacement> = DEFAULT_WIDGET_PLACEMENTS,
    val widgetRestores: List<WidgetRestore> = emptyList(),
    val googleSearch: Boolean = true,
    val compact: LayoutPreset = defaultPreset(LayoutScreen.COVER),
    /** The inner screen held upright, when it has a layout of its own; null means it uses [expanded], as it always did. */
    val portrait: LayoutPreset? = null,
    val expanded: LayoutPreset = LayoutPreset(),
    val labels: Boolean = true,
    val verticalStatus: Boolean = true,
    /**
     * What Full-Width Home replaced, so turning it off puts it back: the dock placement of each screen it was turned on
     * for (by [LayoutScreen] name) and whether the status Side Bar was showing ("status"). Empty when it is off.
     */
    val fullWidthRestore: Map<String, String> = emptyMap(),
    /** Mirror the side rail (dock, status, controls) to the left edge. */
    val leftHanded: Boolean = false,
    /** App ids kept out of All apps and app search (Home shortcuts are unaffected). */
    val hiddenApps: Set<String> = emptySet(),
    /** Show the vertical island (media and live progress) in the side rail. */
    val island: Boolean = true,
    /** Top pulls open Folio's iOS-style panels instead of the Android system shade. */
    val folioPanels: Boolean = true,
    val minPages: Int = 1,
    /** Home pages the person hid in the Page overview, by real page number. They keep their apps; see [HomePages]. */
    val hiddenPages: Set<Int> = emptySet(),
    val statusStyle: StatusStyle = StatusStyle(),
    val foldEffect: Boolean = true,
    val foldIntensity: Float = 1f,
    /** Fold style: blur only (false) or iPhone Duo — still 1:1 right half plus blur (true). */
    val foldSnapshot: Boolean = false,
    /** Duet's look (style and its sliders). */
    val duet: com.mccal.folio.duet.DuetOptions = com.mccal.folio.duet.DuetOptions(),
    val stayAwakeOnFold: Boolean = true,
    /** Blur of Home behind panels and Spotlight, 0…1. */
    val panelBlur: Float = 1f,
    val notificationClock: Boolean = true,
    val groupNotifications: Boolean = true,
    /** Notification Center in sections: Now, Conversations, the rest, and a closed Quiet (see [notificationBucket]). */
    val notificationSections: Boolean = false,
    val dockEverywhere: Boolean = false,
    /** Buttons in Every App: a large Back / Home / Recents bar over other apps (Folio's accessibility service). */
    val buttonBar: Boolean = false,
    /** Bar height in dp (44 standard, 52 large, 60 extra large) and width as a share of the screen. */
    val buttonBarHeight: Float = 52f,
    val buttonBarWidth: Float = .5f,
    /** Android's Back · Home · Recents order instead of Samsung's Recents · Home · Back. */
    val buttonBarAndroidOrder: Boolean = false,
    val buttonBarLight: Boolean = false,
    /** Fades the bar when you haven't touched it for a moment. */
    val buttonBarFade: Boolean = true,
    val iconStyle: IconStyle = IconStyle.DEFAULT,
    val standBy: Boolean = true,
    /** StandBy while charging on its side and still (iPhone's rule), on any screen. */
    val standByCharging: Boolean = true,
    /** StandBy in a tent on the cover screen, off the charger too; the Fold only shows a tent past halfway. */
    val standByTent: Boolean = false,
    /** Angles the person taught StandBy, for a stand that doesn't hold the phone on its side. */
    val standByStands: List<StandAngle> = emptyList(),
    /** StandBy 2 tweak switch (looks, cards and night options on top of StandBy; see [STANDBY2_ID]). */
    val standBy2: Boolean = false,
    /** Spotlight sections the user turned off (names of [SpotlightSection]). */
    val spotlightHidden: Set<String> = emptySet(),
    /** Engine for Enter in search: a [WebSearchTarget] name. */
    val searchEngine: String = "GOOGLE",
    /** Your own search address for Search with Enter, used when [searchEngine] is CUSTOM: see [customSearchUrl]. */
    val searchCustomUrl: String = "",
    /** Island system pop-ups the user turned off (IslandEventKind names). */
    val islandEventsOff: Set<String> = emptySet(),
    val libraryCategories: Boolean = true,
    /** The Personal and Work switch in the App Library (only shown with a work profile); off shows personal apps only. */
    val libraryWork: Boolean = true,
    val iconTint: Long = FolioColors.Value.Warning,
    val iconShape: IconShape = IconShape.DEFAULT,
    /** Package of the selected third-party icon pack, or null for app icons. */
    val iconPack: String? = null,
    val badgeStyle: BadgeStyle = BadgeStyle.DOT,
    val badgeColor: BadgeColor = BadgeColor.RED,
    val badgeLook: BadgeLook = BadgeLook.IOS,
    val badgeSize: BadgeSize = BadgeSize.STANDARD,
    /** Clear Badges When Opened: an app's badge goes quiet once you open it (see [BadgesWhenOpened]). */
    val badgesWhenOpened: Boolean = false,
    /** Badge counts already seen, by package name: the count that was showing when the app was last opened. */
    val badgesSeen: Map<String, Int> = emptyMap(),
    /** iOS "Search" capsule on Home in place of the page dots. */
    val homeStrip: HomeStrip = HomeStrip.SEARCH,
    /** Swipe down on Home (below the top edge) opens Spotlight. */
    /** Swipe down on Home: SPOTLIGHT, NOTIFICATIONS (Folio's or Android's, whichever the panels setting says) or OFF. */
    val swipeDownHome: String = "SPOTLIGHT",
    /** App for messaging contacts from Spotlight: null = default texting app, or OpenBubbles/BlueBubbles. */
    val messagesApp: String? = null,
    val messagesAvoidDouble: Boolean = true,
    val islandAlerts: Boolean = false,
    val islandAlertAppsOff: Set<String> = emptySet(),
    /** Control Center's small controls, in order (names of [CcControl]). */
    val ccControls: List<String> = CcControl.DEFAULTS,
    /** Places made in the Control Center editor (FeatureGate.CC_EDITOR); null until the person moves something. */
    internal val ccLayout: CcSavedLayout? = null,
    val ccSize: PanelSize = PanelSize.STANDARD,
    /** Unfolded: Control Center in the middle instead of under the right-hand pull. */
    val ccCentered: Boolean = false,
    /** Control Center sits under the top left corner on a wide window (left handed); [ccCentered] wins when both are set. */
    val ccLeft: Boolean = false,
    /** How Control Center's tiles are drawn: Clear glass, Frosted or Solid. */
    val ccLook: CcLook = CcLook.CLEAR,
    /** Control Center's pages, sliders and tap behavior (FeatureGate.CC_SETTINGS_V2); the defaults are what it always did. */
    val ccOptions: CcOptions = CcOptions(),
    /** Unfolded: iPad-style Notification Center (clock left, notifications right). */
    val ncLayout: NcLayout = NcLayout.FULL_SCREEN,
    /** Shortcuts that open the shade (a phone's one-hand operation, a Routine) draw Folio's panels over the open app instead of the phone's. */
    val shadeOverApps: Boolean = false,
    /** A pull down on the top edge of any app opens Folio's panels (needs [shadeOverApps]). */
    val shadePull: Boolean = false,
    /** In an app that hides the status bar, two small tabs at the top edge take over from the pull (needs [shadePull]). */
    val shadePullTab: Boolean = true,
    /** What that pull opens: both panels by half (the start), or only Notification Center or only Control Center. */
    val pullTarget: PullTarget = PullTarget.BOTH,
    /** Smart Stacks: widget placement slot → extra widget ids stacked behind that placement's widget. */
    val widgetStacks: Map<Int, List<Int>> = emptyMap(),
    /** Smart Rotate: stacks move to the widget that matters now. */
    val stackRotate: Boolean = true,
    /** Live activities (music, calls, timers…) under the status in the side rail instead of at the camera. Off: the island stays on the camera. */
    val railActivities: Boolean = false,
    /** iOS "Newly Downloaded Apps": false = App Library only (Android's way), true = also add to Home. */
    val addNewAppsToHome: Boolean = false,
    /** Beta: save Home before big changes so they can be restored (Settings › Backup › Layout History). */
    val layoutHistory: Boolean = false,
    /** Beta: a dot under dock apps used in the last hour (needs Usage Access). */
    val dockRecentDots: Boolean = false,
    val focusModes: List<FocusMode> = DEFAULT_FOCUS_MODES,
    /** The Focus that's on, by id; null when none. */
    val activeFocus: String? = null,
    /** The page left of Home: "TODAY" (Folio's Today View) or "DISCOVER" (Google Discover). */
    val leftPage: String = "TODAY",
    val todayWidgets: List<TodayWidget> = DEFAULT_TODAY_WIDGETS,
    /** Unfolded: "PAGE" (swipe left of Home), "BESIDE" (always next to Home, iPad-style) or "OFF". */
    val todayUnfolded: String = "PAGE",
    /** Unfolded: brings left and right pages closer together when flat for a uniform two-page layout. */
    val unfoldedSeamlessGap: Boolean = true,
    /** The row of suggested apps at the top of Today View. The Suggestions widget and Spotlight have their own switches. */
    val todaySuggestions: Boolean = true,
    /** Show Android's own home-screen wallpaper behind Folio (live wallpapers included) instead of Folio's background. */
    val systemWallpaper: Boolean = false,
    /** Text drawn on the wallpaper: "AUTO" follows the wallpaper, "LIGHT" white, "DARK" dark. */
    val homeInk: String = "AUTO",
    /** iOS-style tinted materials: Home's glass takes on the wallpaper's color. */
    val tintedGlass: Boolean = true,
    /** Wallpaper Tint for glass (Clear ↔ Tinted), 0–1; half is Folio's original tint. Used while [tintedGlass] is on. */
    val glassTint: Float = .5f,
    /** Accessibility › Reduce Transparency: glass becomes nearly solid (also follows Android's high contrast). */
    val reduceTransparency: Boolean = false,
    /** Accessibility › Stronger label contrast: Home's app and folder names get a soft pill behind them and Medium weight. */
    val strongerLabels: Boolean = false,
    /** Accessibility › Follow Battery Saver: while Android's Battery Saver is on, Home draws without its costly looks. Never changes the settings below. */
    val followBatterySaver: Boolean = true,
    /** Black rounded corners over Home, like the iPhone Duo concept (issue #8). */
    val roundedCorners: Boolean = false,
    /** Dock along the bottom on phone-sized screens (the cover) in portrait, instead of on the Side Bar. */
    val cornerRadius: Float = 40f,
    /** Frost behind Home's widgets (0 = clear, 1 = solid). The Side Bar's is statusStyle.railGlass. */
    val widgetGlass: Float = .26f,
    val folderColumns: Int = 0,
    /** Tweaks the user has added from the Tweak Library; only these show in Settings › Tweaks. */
    val installedTweaks: Set<String> = emptySet(),
    val folderBackground: FolderBackground = FolderBackground.GLASS,
    val labelSize: LabelSize = LabelSize.STANDARD,
    val motionSpeed: MotionSpeed = MotionSpeed.STANDARD,
    val holdDelay: HoldDelay = HoldDelay.STANDARD,
    /** Settings › Accessibility › Reduce Motion: fades instead of slides and pops, no wiggle. Android's Remove animations turns it on too. */
    val reduceMotion: Boolean = false,
    /** How Home pages move as you swipe between them. [PageEffect.NONE] is the default and the flat swipe. */
    val pageEffect: PageEffect = PageEffect.NONE,
    /** The effect Flipbook's switch turns back on: the last one chosen, so Carousel survives an off and on. */
    val lastPageEffect: PageEffect = PageEffect.CUBE,
    /** Page effects installed from Market packages, by package id. Listed in the picker next to the built-ins. */
    val packagedEffects: List<PackagedPageEffect> = emptyList(),
    /** The packaged effect chosen in the picker, by package id; drawn only while [pageEffect] isn't None. */
    val packagedEffectId: String? = null,
    /**
     * Packaged effects whose curves oscillate that the person turned on anyway, after the warning that they may pulse
     * or flash: package id to the curves' fingerprint ([PageEffectSpec.curvesFingerprint]). An update that changes the
     * curves no longer matches, so Folio asks again. Never in a backup.
     */
    val oscillationOk: Map<String, String> = emptyMap(),
    /** Strength of the thin light outline around widgets and Side Bar capsules (0 = none). */
    val glassOutline: Float = .16f,
    /** Darken the wallpaper while Folio's dark appearance is on. */
    val dimWallpaperDark: Boolean = true,
    /**
     * iOS's legibility gradient: darken the top and bottom of the background so white text reads over a pale
     * wallpaper (A11Y-9). See [HomeScrim] for what it draws and how it composes with [dimWallpaperDark] and [homeInk].
     */
    val homeScrim: Boolean = true,
    /** Liquid Glass (Settings › Wallpaper & Appearance): off until switched on. See [LiquidGlass]. */
    val liquidGlass: LiquidGlass = LiquidGlass(),
    /** Tinted icons use the wallpaper's color instead of [iconTint]. */
    val iconTintFromWallpaper: Boolean = false,
    /** Velvet-style: notification cards take on their app icon's color. */
    val tintNotifications: Boolean = true,
    /** ColorFlow-style: music cards and the island's sound bars take on the album art's color. */
    val tintMedia: Boolean = true,
    /** Harbor-style: dock icons magnify under your finger. */
    val dockMagnify: Boolean = false,
    /** Velox-style: swipe up on a Home app icon for its quick panel. */
    val appPanels: Boolean = true,
    /** Activator-style trigger → action (names of [FolioTrigger] → [FolioAction]). */
    val triggerActions: Map<String, String> = emptyMap(),
    val haptics: Boolean = true,
    /** Areas whose haptics are turned off on their own, under the master [haptics] switch. Empty: every area follows it. */
    val hapticOff: Set<HapticSurface> = emptySet(),
    /** iPhone-style cover shown when unlocking straight to Home. */
    val lockCover: Boolean = true,
    /** Per-screen overrides for tweaks: feature id → screen → "ON"/"OFF" (absent = follow the main switch). */
    val featureScopes: Map<String, Map<String, String>> = emptyMap(),
    /** Settings a tweak offers on its own page: tweak id → option id → value (see [TweakOptions]). Absent = the default. */
    val tweakOptions: Map<String, Map<String, String>> = emptyMap(),
    /** Axon-style app icon row above notifications. */
    val notificationAppRow: Boolean = true,
    /** Drag along the Search pill or page dots to scrub pages. */
    val pageScrub: Boolean = true,
    /** Android wallpaper shifts slightly as pages change. */
    val wallpaperMotion: Boolean = true,
    /** Live Clock and Calendar icons. */
    val liveIcons: Boolean = true,
    /** Live Clock and Calendar look: AUTO (match the icons around them), LIGHT or DARK. */
    val liveIconLook: String = "AUTO",
    /** Optional tint per folder id (ARGB). */
    val folderColors: Map<String, Long> = emptyMap(),
    /** Optional custom width/height per folder id, from dragging its resize handle; absent means automatic. */
    val folderSizes: Map<String, FolderSize> = emptyMap(),
    /** Optional color/weight per Big Clock, keyed by its widget slot since more than one can be on Home. */
    val bigClockStyles: Map<Int, BigClockStyle> = emptyMap(),
    /** Icon Stacks: anchor app id → the apps that fan out when you swipe down on it. */
    val iconStacks: Map<String, List<String>> = emptyMap(),
    /** Custom app names by app id; apps without an entry keep the name Android reports. */
    val appNames: Map<String, String> = emptyMap(),
    /** Icon looks chosen for single apps (long-press, More, Edit Icon); an app not here follows the launcher. */
    val appIconStyles: Map<String, AppIconOverride> = emptyMap(),
    /** Swipe up, swipe down and double tap actions chosen for single apps; an app not here keeps today's behavior. */
    val iconActions: Map<String, IconActions> = emptyMap(),
    /** The App Library as the person arranged it ([FeatureGate.LIBRARY_REVAMP]); the default is today's library. */
    val libraryOrganization: LibraryOrganization = LibraryOrganization(),
    /** Per-page looks by real Home page number (pages without an entry use Home's settings). */
    val pageStyles: Map<Int, PageStyle> = emptyMap(),
    val islandEverywhere: Boolean = false,
    /** The island steps aside for full-screen video and games (on), and for landscape apps (off). */
    val islandHideFullScreen: Boolean = true,
    val islandHideLandscape: Boolean = false,
    /** With [islandHideLandscape] on, hide the island on the unfolded screen too; it is always wider than tall, so off keeps it showing there. */
    val islandHideLandscapeInner: Boolean = false,
    /** Home Screen & Dock › Layout › Rows: 0 = Automatic (More rows), 4 = always four app rows. */
    val homeRows: Int = 0,
    /** App rows that last fit the cover-class and the inner-class Home (0 = not measured yet); see [homeAppRows]. */
    val homeFitCompact: Int = 0,
    val homeFitExpanded: Int = 0,
    /** Simple Mode's Home (SimpleMode.kt) while it is on; null when it is off. */
    val simple: SimpleSetup? = null,
    /** The same for the upright inner screen, kept apart so it and the sideways inner screen stop overwriting each other. */
    val homeFitUpright: Int = 0,
    val loading: Boolean = true,
    /** Home's own apps are in. At a start they come ahead of the rest, while [loading] stays true (not saved). */
    val homeAppsLoaded: Boolean = false,
    val error: String? = null,
) {
    val order: List<String> get() = homeSlots.filterNotNull()
    val widgets: List<Int> get() = layout.widgets
    val layout: HomeLayout get() = HomeLayout(homeSlots, dock, widgetPlacements, folders, widgetRestores, leadingSlots, minPages)
    val homePages get() = layout.pageCount
    /** App rows a fixed Rows setting gives every screen, or the fewest any measured screen fits when Automatic and the screen is not measured yet. */
    val homeAppRows: Int get() = effectiveHomeRows(homeRows, homeFitCompact, homeFitExpanded, homeFitUpright)
    /**
     * App rows for the screen Home is on now. Automatic gives each screen the rows that fit it, so a tall phone fills its
     * height and a foldable's screens are separate layouts, each using its own room (#13). A screen not measured yet
     * uses the fewest rows another screen fits. Pages with apps in rows a smaller screen lacks draw taller there (see
     * shownHomeRows), so nothing is lost. A fixed Rows setting is the same on every screen.
     */
    fun homeAppRowsFor(screen: LayoutScreen): Int = if (homeRows > 0) homeAppRows else automaticHomeRowsFor(screen)
    /** What Automatic gives [screen]: its own measured rows, else [automaticHomeRows]. */
    fun automaticHomeRowsFor(screen: LayoutScreen): Int =
        // The open screen held upright without a layout of its own shows the inner screen's layout, so it takes that fit.
        homeFitFor(if (screen == LayoutScreen.INNER_UPRIGHT && portrait == null) LayoutScreen.INNER else screen).takeIf { it > 0 }?.coerceIn(BASE_APP_ROWS, MAX_APP_ROWS) ?: automaticHomeRows
    /** What Automatic would give, whatever fixed Rows value is chosen, so the menu can name it honestly. */
    val automaticHomeRows: Int get() = effectiveHomeRows(0, homeFitCompact, homeFitExpanded, homeFitUpright)
    /** Home can be drawn complete: its apps are in, or loading has ended (or failed). */
    val homeReady: Boolean get() = homeAppsLoaded || !loading
}

/**
 * Every app the saved state remembers something about: where it is on Home, the dock, folders and stacks, and a name or
 * icon look chosen for it. When one is no longer installed, all of that goes, so nothing stale comes back with it.
 */
internal fun LauncherState.trackedAppIds(): List<String> =
    homeSlots.filterNotNull() + leadingSlots.filterNotNull() + dock.filterNotNull() + folders.flatMap { it.appIds } +
        iconStacks.keys + iconStacks.values.flatten() + appNames.keys + appIconStyles.keys + iconActions.keys

/**
 * Full-Width Home turned on or off for [screen]: a bottom dock and no status Side Bar, or what they were before. Turning
 * it on remembers the dock placement (and whether the Side Bar showed) so turning it off puts back exactly that, not a
 * guess; with nothing remembered, off goes back to the automatic dock and the Side Bar.
 */
internal fun LauncherState.withFullWidthHome(screen: LayoutScreen, on: Boolean): LauncherState {
    val now = presetFor(screen)
    val key = screen.name
    return if (on) {
        val remembered = fullWidthRestore.toMutableMap()
        // Even a dock that was already at the bottom: the entry is also what marks this screen as in Full-Width Home.
        remembered[key] = now.dockPlacement.name
        if ("status" !in remembered) remembered["status"] = verticalStatus.toString()
        withPreset(screen, now.copy(dockPlacement = DockPlacement.BOTTOM)).copy(verticalStatus = false, fullWidthRestore = remembered)
    } else {
        val before = DockPlacement.parse(fullWidthRestore[key] ?: DockPlacement.AUTOMATIC.name)
        val rest = fullWidthRestore - key
        // The Side Bar comes back once no screen is still in Full-Width Home by way of a remembered placement.
        val bringBack = rest.keys.none { it != "status" }
        withPreset(screen, now.copy(dockPlacement = before)).copy(
            verticalStatus = if (bringBack) fullWidthRestore["status"]?.toBooleanStrictOrNull() ?: true else verticalStatus,
            fullWidthRestore = if (bringBack) emptyMap() else rest)
    }
}

/**
 * Forgets that [screen] was in Full-Width Home, for when the screen itself goes away (the upright layout is merged back
 * into the inner one). The Side Bar returns once no screen is left in it.
 */
internal fun LauncherState.withoutFullWidthEntry(screen: LayoutScreen): LauncherState {
    if (screen.name !in fullWidthRestore) return this
    val rest = fullWidthRestore - screen.name
    val bringBack = rest.keys.none { it != "status" }
    return copy(verticalStatus = if (bringBack) fullWidthRestore["status"]?.toBooleanStrictOrNull() ?: true else verticalStatus,
        fullWidthRestore = if (bringBack) emptyMap() else rest)
}

/** [preset] saved for [screen]; the upright inner screen without a layout of its own edits the inner one. */
/** The app rows last measured for [screen] (0 = not measured yet). */
internal fun LauncherState.homeFitFor(screen: LayoutScreen): Int = when (screen) {
    LayoutScreen.COVER -> homeFitCompact
    LayoutScreen.INNER -> homeFitExpanded
    LayoutScreen.INNER_UPRIGHT -> homeFitUpright
}

internal fun LauncherState.withHomeFit(screen: LayoutScreen, rows: Int): LauncherState = when (screen) {
    LayoutScreen.COVER -> copy(homeFitCompact = rows)
    LayoutScreen.INNER -> copy(homeFitExpanded = rows)
    LayoutScreen.INNER_UPRIGHT -> copy(homeFitUpright = rows)
}

internal fun LauncherState.withPreset(screen: LayoutScreen, preset: LayoutPreset): LauncherState = when (screen) {
    LayoutScreen.COVER -> copy(compact = preset)
    LayoutScreen.INNER -> copy(expanded = preset)
    LayoutScreen.INNER_UPRIGHT -> if (portrait != null) copy(portrait = preset) else copy(expanded = preset)
}

/** The saved layout [screen] uses: the upright inner screen falls back to the inner one until it has its own. */
fun LauncherState.presetFor(screen: LayoutScreen): LayoutPreset = when (screen) {
    LayoutScreen.COVER -> compact
    LayoutScreen.INNER -> expanded
    LayoutScreen.INNER_UPRIGHT -> portrait ?: expanded
}

/** Every app id Home shows without opening an app: its pages, the dock, and the apps in its folders and icon stacks. */
internal fun LauncherState.homeAppIds(): Set<String> =
    ((homeSlots + leadingSlots + dock).filterNotNull().filterNot(::isFolderId) + folders.flatMap { it.appIds } +
        iconStacks.keys + iconStacks.values.flatten()).toSet()

/**
 * Home's apps, shown ahead of the full list at a start. [LauncherState.loading] stays true, so nothing that needs
 * every app (reconciling, restoring, the App Library) acts on the part, and a full list is never replaced by it.
 */
internal fun LauncherState.withHomeApps(home: List<AppEntry>): LauncherState =
    if (!loading || apps.isNotEmpty() || home.isEmpty()) this else copy(apps = home.withAppNames(appNames), homeAppsLoaded = true)

/**
 * Automatic: the fewest rows any of this device's screens has room for (screens not measured yet don't count, and
 * nothing measured means four). A fixed setting is used as is.
 */
fun effectiveHomeRows(setting: Int, fitCompact: Int, fitExpanded: Int, fitUpright: Int = 0): Int =
    (if (setting > 0) setting else listOf(fitCompact, fitExpanded, fitUpright).filter { it > 0 }.minOrNull() ?: BASE_APP_ROWS)
        .coerceIn(BASE_APP_ROWS, MAX_APP_ROWS)

/**
 * The newest saved-state schema this build reads. 12: an arranged App Library; 11: Hide in Landscape on the unfolded screen; 10: icon actions; 9: 36-cell Home pages (More rows); 6–8 had 24.
 * A save is written with [stateSchemaFor], not always with this number.
 */
const val STATE_SCHEMA = 12

/** Where [LauncherState.libraryOrganization] is saved, in `launcher/state` and in Layout Backup; only when it is not the default. */
internal const val LIBRARY_ORGANIZATION_KEY = "libraryOrganization"

/**
 * The schema a save is written with: the lowest one that holds everything in it. A phone that uses nothing from schema 10
 * keeps writing 9, so an older Folio still reads it. A phone with icon actions writes 10, and an older Folio then refuses
 * the file and says so (the damaged-state path) instead of reading it, dropping the actions on its next save, and losing
 * them without a word when the newer Folio comes back.
 */
internal fun stateSchemaFor(s: LauncherState) = when {
    !s.libraryOrganization.isDefault -> 12
    s.islandHideLandscapeInner -> 11
    s.iconActions.isNotEmpty() -> 10
    else -> 9
}

/** Whether this save should keep the schema 9 file it is about to replace: it writes schema 10 over an older read and no copy exists yet. */
internal fun v9BackupNeeded(sourceSchema: Int, writtenSchema: Int, hasBackup: Boolean) = sourceSchema < 10 && writtenSchema >= 10 && !hasBackup

/** Same for the first save that writes schema 11 over a schema 10 file. */
internal fun v10BackupNeeded(sourceSchema: Int, writtenSchema: Int, hasBackup: Boolean) = sourceSchema < 11 && writtenSchema >= 11 && !hasBackup

/** Same for the first save that writes schema 12 (an arranged App Library) over a schema 11 file. */
internal fun v11BackupNeeded(sourceSchema: Int, writtenSchema: Int, hasBackup: Boolean) = sourceSchema < 12 && writtenSchema >= 12 && !hasBackup

/**
 * The schema that brought More rows. A save older than this was arranged in four rows, and keeps them; anything
 * from this schema on already had Automatic. Pinned to 9 rather than following [STATE_SCHEMA], or the next schema
 * bump would start treating 0.6.5 saves as old and take their Automatic rows away.
 */
const val MORE_ROWS_SCHEMA = 9

/**
 * Home's state. A [readOnly] model (Discover's) shows the saved Home but never saves it, and never takes Home's place as
 * [FolioSettingsBridge.liveModel], so a tile or Focus change made while it exists still reaches the model Home saves from.
 */
class LauncherModel(application: Application, private val readOnly: Boolean) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, readOnly = false)

    companion object {
        /** For windows beside Home, like Discover: see [readOnly]. */
        val readOnlyFactory = viewModelFactory {
            initializer { LauncherModel(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!, readOnly = true) }
        }
    }
    private data class RefreshedApps(val entries: List<AppEntry>, val profiles: List<AppProfile>,
        val authoritativeProfiles: Set<Long>, val removedProfiles: Set<Long>, val disabled: Set<Pair<Long, String>> = emptySet(),
        val heldBack: Set<Long> = emptySet())
    private data class UndoImportSettings(val compact: LayoutPreset, val expanded: LayoutPreset, val labels: Boolean,
        val googleSearch: Boolean, val verticalStatus: Boolean, val portrait: LayoutPreset? = null)
    private val prefs = application.getSharedPreferences("launcher", 0)
    private val launcherApps = application.getSystemService(LauncherApps::class.java)
    private val userManager = application.getSystemService(UserManager::class.java)
    private val appCatalogPrefs = application.getSharedPreferences("app_catalog", 0)
    private val legacyRaw = traced("Folio.readState") { prefs.getString("state", null) }
    private val sourceSchema = runCatching { JSONObject(legacyRaw ?: "{}").optInt("schema", 1) }.getOrDefault(1)
    private var needsMigration = sourceSchema < 2
    private var statePayloadInvalid = false
    private val mutable = MutableStateFlow(load())
    private val saver = LatestWinsSaver(viewModelScope, ::encodeState, ::writeState)
    val state = mutable.asStateFlow()
    private var undoLayout: Pair<HomeLayout, HomeLayout>? = null
    /** What Undo just took back, as (the layout now, the layout it undid): Redo puts the second back while the first is still what Home shows. */
    private var redoPair: Pair<HomeLayout, HomeLayout>? = null
    private var undoImportSettings: UndoImportSettings? = null
    /**
     * What a page move or hide changed besides the layout (page looks, hidden pages, Focus page sets), as (before, after, the
     * layout that edit left). Undo puts it back only while it is still the edit being undone, so the one Undo covers all of it.
     */
    private var pageSideUndo: Triple<PageSide, PageSide, HomeLayout>? = null
    private var lastMoveOrder: List<Int>? = null
    /**
     * Smart Stacks a restored backup took off Home because an old overflow widget in it kept their slot number, with the
     * layout that restore made. They count only while that restore is still the one Undo would take back.
     */
    private var setAsideStacks: Pair<HomeLayout, Map<Int, List<Int>>>? = null
    private fun stacksForUndo(): Map<Int, List<Int>> = setAsideStacks?.takeIf { it.first == undoLayout?.second }?.second.orEmpty()
    private var refreshing = false
    private var refreshPending = false
    private val invalidatedPackages = mutableSetOf<Pair<Long, String>>()
    private val removedPackages = mutableSetOf<Pair<Long, String>>()
    private val unavailablePackages = mutableSetOf<Pair<Long, String>>()
    /** New downloads waiting for the refresh that brings their apps in (for "Add to Home Screen"). */
    private val addedPackages = mutableSetOf<String>()
    /** Shortcuts just accepted from a pin request, to put on Home once the refresh brings them in (package, shortcut id). */
    private val pendingShortcuts = mutableSetOf<Pair<String, String>>()

    /** After Android pins a shortcut for Folio, refresh and place it in the first free spot on Home. */
    fun placePinnedShortcut(packageName: String, shortcutId: String) {
        pendingShortcuts += packageName to shortcutId
        refresh(packageName)
    }

    /** Deletes a pinned shortcut (iOS "Delete Bookmark"): unpins it in Android, which removes it from Home and the App Library. */
    fun deleteShortcut(app: AppEntry) {
        val id = app.shortcutId ?: return
        runCatching {
            val remaining = launcherApps.getShortcuts(LauncherApps.ShortcutQuery().setPackage(app.packageName)
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED), app.user)?.map { it.id }.orEmpty() - id
            launcherApps.pinShortcuts(app.packageName, remaining, app.user)
        }
        setPinned(app.id, false)
        removedPackages += app.userSerial to app.packageName
        refresh(app.packageName, app.user)
    }
    // Accessed only in the serialized IO refresh. Returning Home reuses existing bitmaps.
    private val iconCache = mutableMapOf<String, AppEntry>()
    private var iconConfiguration = ""
    /** Set by [reloadIcons]; the refresh that follows drops every cached icon. */
    @Volatile private var iconsStale = false
    /** Icons kept between starts; used in a refresh only once their fingerprint was checked. */
    private val savedIcons = SavedIcons(java.io.File(application.cacheDir, "icons"))
    @Volatile private var savedIconsChecked = false
    /** Icons loaded in this refresh, saved once its list is shown. */
    private val unsavedIcons = java.util.Collections.synchronizedList(mutableListOf<SavedIcons.Saved>())
    private val folioVersionCode by lazy {
        runCatching { getApplication<Application>().let { it.packageManager.getPackageInfo(it.packageName, 0).longVersionCode } }.getOrDefault(0L)
    }
    internal var completedRefreshes = 0
        private set
    /** Whether a refresh has listed this phone's apps. A damaged layout's stand-in starts with none, and with loading already false. */
    val appsListed get() = completedRefreshes > 0
    /** Whether apps are being listed right now (so not listed yet is still loading, not a failure). */
    val listingApps get() = refreshing
    private val callback = object : LauncherApps.Callback() {
        override fun onPackageAdded(packageName: String, user: UserHandle) {
            LibraryCategory.forget(packageName)
            // A package Folio didn't know is a new download (not an update or a profile coming back).
            if (mutable.value.apps.none { it.packageName == packageName }) {
                NewApps.mark(getApplication(), packageName)
                addedPackages += packageName
            }
            refresh(packageName, user)
        }
        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            LibraryCategory.forget(packageName)
            removedPackages += userManager.getSerialNumberForUser(user) to packageName
            refresh(packageName, user)
        }
        override fun onPackageChanged(packageName: String, user: UserHandle) { LibraryCategory.forget(packageName); refresh(packageName, user) }
        // Apps update their dynamic shortcuts often; only pinned ones matter to Home.
        override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<android.content.pm.ShortcutInfo>, user: UserHandle) {
            if (shortcuts.any { it.isPinned } || mutable.value.apps.any { it.isShortcut && it.packageName == packageName }) refresh(packageName, user)
        }
        override fun onPackagesAvailable(packages: Array<out String>, user: android.os.UserHandle, replacing: Boolean) {
            packages.forEach {
                LibraryCategory.forget(it)
                val key = userManager.getSerialNumberForUser(user) to it
                invalidatedPackages += key; unavailablePackages -= key
            }; refresh()
        }
        override fun onPackagesUnavailable(packages: Array<out String>, user: android.os.UserHandle, replacing: Boolean) {
            // A package update temporarily hides activities; don't erase its pins or dock slot.
            packages.forEach {
                val key = userManager.getSerialNumberForUser(user) to it
                invalidatedPackages += key; unavailablePackages += key
            }; refresh()
        }
    }

    init {
        launcherApps.registerCallback(callback); refresh()
        if (!readOnly) FolioSettingsBridge.liveModel = java.lang.ref.WeakReference(this)
    }

    /** Settings › Refresh Icons: for a theme app that changes icons without telling launchers (#19). */
    fun reloadIcons() { iconsStale = true; IconPacks.clear(); refresh() }

    fun refresh(invalidatedPackage: String? = null, user: UserHandle = Process.myUserHandle()) {
        invalidatedPackage?.let { invalidatedPackages += userManager.getSerialNumberForUser(user) to it }
        if (refreshing) { refreshPending = true; return }
        refreshing = true
        val invalidated = invalidatedPackages.toSet()
        val removed = removedPackages.toSet()
        val temporarilyUnavailable = unavailablePackages.toSet()
        invalidatedPackages.clear()
        removedPackages.clear()
        val resources = getApplication<Application>().resources
        val configuration = resources.configuration.let { "${it.densityDpi}|${it.locales.toLanguageTags()}|${it.uiMode}|${assetsSequence(it.toString())}" }
        // At a start nothing is cached yet: Home's own apps come first (J1 in docs/standards/performance.md).
        val homeFirst = mutable.value.takeIf { it.apps.isEmpty() && !needsMigration && !statePayloadInvalid }?.homeAppIds().orEmpty()
        viewModelScope.launch {
            try {
                val home = withContext(Dispatchers.IO) {
                    if (iconsStale) caught("Home: forgetting saved icons") { savedIcons.clear() }
                    if (configuration != iconConfiguration || iconsStale) { iconCache.clear(); iconConfiguration = configuration; iconsStale = false }
                    savedIconsChecked = caught("Home: checking saved icons") {
                        savedIcons.check("$configuration|${Build.FINGERPRINT}|$folioVersionCode")
                    }.isSuccess
                    // Only what this refresh loads is saved: an earlier one that failed may have drawn under another fingerprint.
                    unsavedIcons.clear()
                    iconCache.keys.removeAll { key -> parseProfileAppId(key)?.let { identity ->
                        val serial = identity.userSerial ?: userManager.getSerialNumberForUser(Process.myUserHandle())
                        serial to (ComponentName.unflattenFromString(identity.component)?.packageName ?: "") in invalidated
                    } == true }
                    if (homeFirst.isEmpty()) emptyList() else caught("Home: loading its apps first") {
                        traced("Folio.loadHomeApps") { homeEntries(homeFirst, resources.displayMetrics.densityDpi, invalidated) }
                    }.getOrDefault(emptyList())
                }
                mutable.update { it.withHomeApps(home) }
                val apps = withContext(Dispatchers.IO) {
                    val collator = Collator.getInstance()
                    val application = getApplication<Application>()
                    val (personal, personalSerial, associatedSerials, handles, profiles) = appProfiles()
                    val cachedBeforeProfiles = loadCachedApps().filterNot { entry -> entry.userSerial to entry.packageName in removed }
                    val removedProfileSerials = removedProfileSerials(cachedBeforeProfiles, associatedSerials)
                    val cached = cachedBeforeProfiles.filterNot { it.isWork && it.userSerial in removedProfileSerials }
                    val authoritativeProfiles = mutableSetOf<Long>()
                    authoritativeProfiles += removedProfileSerials
                    val listedCounts = mutableMapOf<Long, Int>()
                    val liveApps = handles.flatMap { profile ->
                        val serial = userManager.getSerialNumberForUser(profile)
                        val descriptor = profiles.first { it.userSerial == serial }
                        val activityList = if (descriptor.available) runCatching { launcherApps.getActivityList(null, profile) }.getOrNull() else null
                        if (activityList == null) emptyList() else activityList.also { listedCounts[serial] = it.size }.mapNotNull { info ->
                            activityId(info, serial, personalSerial)?.takeIf { listedInProfile(descriptor.kind, info.applicationInfo?.flags ?: 0) }
                                ?.let { id -> activityEntry(info, id, profile, descriptor, invalidated) }
                        }
                    }
                    // A list that answered is the truth about its profile, unless it came back empty while Home holds apps
                    // from that profile: then it is treated like a profile that could not be asked (see emptyListsToDistrust).
                    val heldBack = emptyListsToDistrust(listedCounts, mutable.value.trackedAppIds(), personalSerial)
                    authoritativeProfiles += listedCounts.keys - heldBack
                    // Pinned shortcuts (e.g. Chrome's "Add to Home screen"). Only the default Home app may read them;
                    // if the query fails, the shortcuts Folio already knows stay put rather than vanish from Home.
                    val shortcuts = handles.flatMap { profile ->
                        val serial = userManager.getSerialNumberForUser(profile)
                        val descriptor = profiles.first { it.userSerial == serial }
                        if (!descriptor.available) return@flatMap emptyList()
                        val pinned = runCatching { launcherApps.getShortcuts(LauncherApps.ShortcutQuery()
                            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED), profile) }.getOrNull()
                            ?: return@flatMap cached.filter { it.isShortcut && it.userSerial == serial }.map { it.copy(available = true) }
                        pinned.filter { it.isEnabled && it.`package` != application.packageName }.map { info ->
                            shortcutEntry(info, profile, descriptor, personalSerial, resources.displayMetrics.densityDpi)
                        }
                    }
                    val live = liveApps + shortcuts
                    val liveIds = live.mapTo(mutableSetOf(), AppEntry::id)
                    val profileBySerial = profiles.associateBy(AppProfile::userSerial)
                    // An app turned off (Settings' Disable, a sleeping app) is still installed but lists no launcher activity:
                    // it keeps its Home and Dock place for when it comes back, unlike one that was uninstalled.
                    val missing = (cached.map(AppEntry::id) + mutable.value.trackedAppIds()).filter { it !in liveIds && !isReservedFolderId(it) }
                        .mapNotNullTo(mutableSetOf()) { id ->
                            val identity = parseProfileAppId(id) ?: return@mapNotNullTo null
                            val serial = identity.userSerial ?: personalSerial
                            val packageName = identity.component.substringBefore('/').takeIf(String::isNotBlank) ?: return@mapNotNullTo null
                            (serial to packageName).takeIf { serial in authoritativeProfiles }
                        }
                    val disabled = keptWhileDisabled(missing) { (serial, packageName) ->
                        handles.firstOrNull { userManager.getSerialNumberForUser(it) == serial }?.let { isDisabledApp(packageName, it) } == true
                    }
                    // The icon Home was showing a moment ago, so an app that is away is dimmed, not replaced by a stand-in.
                    val shownIcons = mutable.value.apps.associate { it.id to it.icon }
                    val unavailable = cached.filter { it.id !in liveIds }.mapNotNull { cachedEntry ->
                        val profile = profileBySerial[cachedEntry.userSerial]
                        val key = cachedEntry.userSerial to cachedEntry.packageName
                        // A successful profile query is authoritative except while Android explicitly
                        // reports a package unavailable (for example during an update).
                        if (cachedEntry.userSerial in authoritativeProfiles && key !in temporarilyUnavailable && key !in disabled) null
                        else cachedEntry.copy(user = profile?.let { p -> handles.firstOrNull { userManager.getSerialNumberForUser(it) == p.userSerial } } ?: personal,
                            profileLabel = profile?.label ?: cachedEntry.profileLabel, available = false, icon = shownIcons[cachedEntry.id] ?: cachedEntry.icon)
                    }
                    val entries = (live + unavailable).distinctBy(AppEntry::id)
                        .sortedWith { a, b -> collator.compare(a.label, b.label) }
                    saveCachedApps(entries)
                    // Spell Chinese names in pinyin here, off the main thread, so search and the A–Z list don't wait.
                    entries.forEach { Pinyin.syllables(it.label) }
                    iconCache.keys.retainAll(entries.map { it.id }.toSet())
                    RefreshedApps(entries, (profiles + unavailable.map { AppProfile(it.userSerial, it.profileLabel, false, it.kind == ProfileKind.WORK,
                        quiet = true, unlocked = false, available = false, kind = it.kind) }).distinctBy(AppProfile::userSerial),
                        authoritativeProfiles.toSet(), removedProfileSerials, disabled, heldBack)
                }
                // Only the model that saves the layout writes these, so a read-only copy (Discover's) adds no second line.
                if (!readOnly && apps.heldBack.isNotEmpty())
                    Diagnostics.event("Home kept its apps: the app list came back empty for ${apps.heldBack.size} profile(s)") // english-only
                // Counted inside the update, written after it: an update can run its block more than once.
                var removedCount = 0
                var trackedCount = 0
                mutable.update { old ->
                    val entries = apps.entries.withAppNames(old.appNames)
                    val profiles = apps.profiles
                    // savedThisRun as well as the flag on disk: a save is written in the background now, so a second
                    // refresh right after the first save must not take the dock for unsaved and build it again.
                    val dock = if (!savedThisRun && !prefs.getBoolean("initialized", false)) initialDock(entries) else old.dock
                    val installed = entries.map { it.id }
                    val legacyPins = if (needsMigration) migrateHomePins(old.order, installed, suggestedPins(entries, dock))
                        else old.homeSlots
                    val pins = if (sourceSchema < 6 && needsMigration) migrateSchema5Apps(legacyPins) else legacyPins
                    val availableIds = entries.mapTo(mutableSetOf(), AppEntry::id)
                    val authoritative = apps.authoritativeProfiles
                    // Screenshot Mode's swap list lives in its own file, so its apps are checked here too.
                    val tracked = old.trackedAppIds() + ScreenshotSwap.chosen(getApplication())
                    val removedIds = removedAppIds(tracked, availableIds,
                        authoritative, temporarilyUnavailable + apps.disabled, removed, userManager.getSerialNumberForUser(Process.myUserHandle()),
                        apps.removedProfiles)
                    removedCount = removedIds.size
                    trackedCount = tracked.filterNot(::isReservedFolderId).toSet().size
                    // iOS "Add to Home Screen": a newly downloaded app also goes to the first free spot on Home.
                    val oldIds = old.apps.mapTo(mutableSetOf(), AppEntry::id)
                    val arrivals = entries.filter { it.packageName in addedPackages && it.id !in oldIds && !it.isWork && !it.isShortcut }
                    val newShortcuts = entries.filter { app -> app.isShortcut && pendingShortcuts.any { it.first == app.packageName && it.second == app.shortcutId } }
                    pendingShortcuts.removeAll { p -> newShortcuts.any { it.packageName == p.first && it.shortcutId == p.second } }
                    addedPackages.removeAll(arrivals.map { it.packageName }.toSet())
                    val homeArrivals = (if (old.addNewAppsToHome) arrivals else emptyList()) + newShortcuts
                    // While a Focus limits Home pages, or pages are hidden, new arrivals go to a page that's showing, not one you can't see.
                    val hiddenCells = FocusPages.hiddenCells(old)
                    val blockedForArrivals = (old.widgetPlacements.filter { it.page >= 0 }.flatMap { it.coveredIndices() } + hiddenCells).toSet()
                    val withArrivals = homeArrivals.fold(pins) { slots, app ->
                        if (app.id in old.dock || app.id in old.leadingSlots || old.folders.any { app.id in it.appIds }) slots
                        else pinHomeApp(slots, app.id, true, blockedForArrivals, old.homeAppRows)
                    }
                    val validPins = withArrivals.map { it?.takeUnless(removedIds::contains) }
                    val validDock = dockWithoutAll(dock, removedIds::contains)
                    val reconciled = reconcileFolders(HomeLayout(validPins, validDock, old.widgetPlacements, old.folders,
                        old.widgetRestores, old.leadingSlots, old.minPages), removedIds)
                    old.copy(apps = entries, profiles = profiles, homeSlots = reconciled.slots, leadingSlots = reconciled.leadingSlots,
                        dock = trimmedDock(reconciled.dock), folders = reconciled.folders,
                        iconStacks = IconStacks.prune(old.iconStacks, old.iconStacks.keys + old.iconStacks.values.flatten() - removedIds),
                        appNames = old.appNames - removedIds, iconActions = old.iconActions - removedIds, appIconStyles = old.appIconStyles - removedIds.also { gone -> AppIconPictures.deleteAll(getApplication(), gone.filter { old.appIconStyles[it]?.hasPicture == true }); ScreenshotSwap.forget(getApplication(), gone) },
                        canUndoEdit = old.canUndoEdit && old.layout == reconciled, loading = false, homeAppsLoaded = true,
                        error = if (statePayloadInvalid) old.error else null)
                }
                if (!readOnly && removedCount > 0) Diagnostics.event("Refresh removed $removedCount of $trackedCount apps Home tracks") // english-only
                if (needsMigration && legacyRaw != null && !prefs.contains("state_v1_backup"))
                    prefs.edit().putString("state_v1_backup", legacyRaw).apply()
                needsMigration = false
                persist()
                completedRefreshes++
                val unsaved = synchronized(unsavedIcons) { unsavedIcons.toList().also { unsavedIcons.clear() } }
                val listed = apps.entries.mapTo(mutableSetOf(), AppEntry::id)
                if (savedIconsChecked) viewModelScope.launch(Dispatchers.IO) {
                    caught("Home: saving icons") { traced("Folio.saveIcons") { savedIcons.write(unsaved); savedIcons.prune(listed) } }
                }
            } catch (_: Exception) {
                mutable.update { it.copy(loading = false, error = getApplication<Application>().getString(R.string.apps_could_not_be_loaded_tap_to_retry)) }
            } finally {
                refreshing = false
                if (refreshPending) { refreshPending = false; refresh() }
            }
        }
    }

    /** Whether [packageName] is installed for [user] but turned off. Not installed at all throws, and counts as not disabled. */
    private fun isDisabledApp(packageName: String, user: UserHandle): Boolean =
        runCatching { !launcherApps.getApplicationInfo(packageName, 0, user).enabled }.getOrDefault(false)

    private fun loadCachedApps(): List<AppEntry> = runCatching {
        val application = getApplication<Application>()
        val personal = Process.myUserHandle()
        val array = JSONArray(appCatalogPrefs.getString("apps", "[]"))
        List(array.length()) { index ->
            val item = array.getJSONObject(index)
            val id = item.getString("id")
            val identity = parseProfileAppId(id) ?: error("Invalid cached app identity")
            val component = ComponentName.unflattenFromString(identity.component) ?: error("Invalid cached component")
            val serial = item.getLong("serial").takeIf { it >= 0 } ?: error("Invalid cached profile")
            val user = userManager.getUserForSerialNumber(serial) ?: personal
            val isWork = item.optBoolean("work", identity.userSerial != null)
            val baseIcon = application.packageManager.defaultActivityIcon
            val icon = runCatching { application.packageManager.getUserBadgedIcon(baseIcon, user) }.getOrDefault(baseIcon)
            AppEntry(id, item.getString("label"), launcherIcon(icon), component, user, serial,
                item.optString("profile", if (isWork) "Work" else "Personal"), isWork, available = false,
                kind = storedProfileKind(item.optString("kind").takeIf(String::isNotEmpty), isWork))
        }
    }.getOrDefault(emptyList())

    private data class AppProfiles(val personal: UserHandle, val personalSerial: Long, val associatedSerials: Set<Long>,
        val handles: List<UserHandle>, val profiles: List<AppProfile>)

    /** The profiles Folio lists apps from (personal, a work profile, clones; see [ProfileKind]), and whether each can list them now. */
    private fun appProfiles(): AppProfiles {
        val personal = Process.myUserHandle()
        val personalSerial = userManager.getSerialNumberForUser(personal)
        val associatedSerials = userManager.userProfiles.mapTo(mutableSetOf(), userManager::getSerialNumberForUser)
        val kinds = launcherApps.profiles
            .filter { profile -> userManager.getSerialNumberForUser(profile) in associatedSerials }
            .distinctBy(userManager::getSerialNumberForUser)
            .associateWith { profile ->
                if (userManager.getSerialNumberForUser(profile) == personalSerial) ProfileKind.PERSONAL
                else launcherProfileKind(launcherApps, profile)
            }
            .filterValues { it != ProfileKind.SKIP }
        val handles = kinds.keys.toList()
        val profiles = handles.map { profile ->
            val serial = userManager.getSerialNumberForUser(profile)
            val kind = kinds.getValue(profile)
            val isPersonal = kind == ProfileKind.PERSONAL
            val quiet = !isPersonal && runCatching { userManager.isQuietModeEnabled(profile) }.getOrDefault(false)
            val unlocked = runCatching { userManager.isUserUnlocked(profile) }.getOrDefault(isPersonal)
            AppProfile(serial, when (kind) { ProfileKind.PERSONAL -> "Personal"; ProfileKind.CLONE -> "Clone"; else -> "Work" },
                isPersonal, kind == ProfileKind.WORK, quiet, unlocked, !quiet && unlocked, kind)
        }
        return AppProfiles(personal, personalSerial, associatedSerials, handles, profiles)
    }

    /**
     * The id Home and the App Library know [info] by, or null for Folio's own components: Folio lists itself only as
     * its Settings app, like iOS Settings in the App Library.
     */
    private fun activityId(info: LauncherActivityInfo, serial: Long, personalSerial: Long): String? {
        val own = getApplication<Application>().packageName
        val component = info.componentName
        if (component.packageName == own && !component.className.startsWith("$FOLIO_CLASSES.${AppIconChoice.ALIAS_PREFIX}")) return null
        // Every alternate icon is its own component; they share one id so switching icons keeps
        // Folio's place on Home, in the dock and in folders.
        val idComponent = if (component.packageName == own) ComponentName(own, "$FOLIO_CLASSES.${AppIconChoice.TEAL.alias}") else component
        return profileAppId(idComponent.flattenToString(), serial, personalSerial)
    }

    /**
     * [info]'s entry: from the icon cache while its label and component still match; else from the icons saved at an
     * earlier start, while the app is unchanged and Android hasn't just said it changed ([invalidated]); else loaded,
     * and saved once the list is shown. A saved icon skips loading the app's label and icon, which is most of a start.
     */
    private fun activityEntry(info: LauncherActivityInfo, id: String, profile: UserHandle, descriptor: AppProfile,
        invalidated: Set<Pair<Long, String>>): AppEntry {
        val sourceDir = info.applicationInfo?.sourceDir.orEmpty()
        val canSave = savedIconsChecked && sourceDir.isNotEmpty()
        if (canSave && iconCache[id] == null && (descriptor.userSerial to info.componentName.packageName) !in invalidated) {
            savedIcons.read(id, info.componentName, sourceDir)?.let { (label, icon) ->
                return AppEntry(id, label, icon, info.componentName, profile, descriptor.userSerial, descriptor.label,
                    !descriptor.isPersonal, available = true, kind = descriptor.kind).also { iconCache[id] = it }
            }
        }
        val label = info.label.toString()
        return iconCache[id]?.takeIf { it.label == label && it.available && it.component == info.componentName } ?: run {
            val icon = runCatching { info.getBadgedIcon(0) }.getOrElse { getApplication<Application>().packageManager.defaultActivityIcon }
            AppEntry(id, label, launcherIcon(icon), info.componentName, profile, descriptor.userSerial, descriptor.label,
                !descriptor.isPersonal, available = true, kind = descriptor.kind).also {
                iconCache[id] = it
                if (canSave) unsavedIcons += SavedIcons.Saved(id, label, it.icon, info.componentName, sourceDir)
            }
        }
    }

    /** A pinned shortcut's id on Home: its app's package, and "#shortcut:" plus the shortcut's own id. */
    private fun shortcutAppId(info: ShortcutInfo, serial: Long, personalSerial: Long): String =
        profileAppId(ComponentName(info.`package`, SHORTCUT_CLASS_PREFIX + info.id).flattenToString(), serial, personalSerial)

    /** A pinned shortcut's entry: from the icon cache while its label still matches, else loaded and cached. */
    private fun shortcutEntry(info: ShortcutInfo, profile: UserHandle, descriptor: AppProfile, personalSerial: Long, densityDpi: Int): AppEntry {
        val id = shortcutAppId(info, descriptor.userSerial, personalSerial)
        val label = (info.shortLabel ?: info.longLabel ?: "Shortcut").toString()
        return iconCache[id]?.takeIf { it.label == label && it.available } ?: run {
            val icon = runCatching { launcherApps.getShortcutBadgedIconDrawable(info, densityDpi) }.getOrNull()
                ?: getApplication<Application>().packageManager.defaultActivityIcon
            AppEntry(id, label, launcherIcon(icon), ComponentName(info.`package`, SHORTCUT_CLASS_PREFIX + info.id), profile,
                descriptor.userSerial, descriptor.label, !descriptor.isPersonal, available = true, kind = descriptor.kind).also { iconCache[id] = it }
        }
    }

    /**
     * Home's apps and pinned shortcuts, built into the icon cache the full list reads, so none is loaded twice. Before,
     * a start loaded every installed app's icon in turn before Home had any.
     */
    private fun homeEntries(ids: Set<String>, densityDpi: Int, invalidated: Set<Pair<Long, String>>): List<AppEntry> {
        val (_, personalSerial, _, handles, profiles) = appProfiles()
        val own = getApplication<Application>().packageName
        return handles.zip(profiles).filter { (_, descriptor) -> descriptor.available }.flatMap { (profile, descriptor) ->
            val serial = descriptor.userSerial
            val apps = runCatching { launcherApps.getActivityList(null, profile) }.getOrNull().orEmpty().mapNotNull { info ->
                activityId(info, serial, personalSerial)?.takeIf { it in ids && listedInProfile(descriptor.kind, info.applicationInfo?.flags ?: 0) }
                    ?.let { activityEntry(info, it, profile, descriptor, invalidated) }
            }
            val shortcuts = runCatching { launcherApps.getShortcuts(LauncherApps.ShortcutQuery()
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED), profile) }.getOrNull().orEmpty()
                .filter { it.isEnabled && it.`package` != own && shortcutAppId(it, serial, personalSerial) in ids }
                .map { shortcutEntry(it, profile, descriptor, personalSerial, densityDpi) }
            apps + shortcuts
        }
    }

    private fun saveCachedApps(apps: List<AppEntry>) {
        val array = JSONArray().also { result -> apps.forEach { app -> result.put(JSONObject()
            .put("id", app.id).put("label", app.label).put("serial", app.userSerial)
            .put("profile", app.profileLabel).put("work", app.isWork).putOpt("kind", storedProfileKind(app.kind))) } }
        appCatalogPrefs.edit().putString("apps", array.toString()).apply()
    }

    private fun initialDock(apps: List<AppEntry>): List<String?> {
        val packages = listOf(
            listOf("com.samsung.android.dialer", "com.google.android.dialer"),
            listOf("com.android.chrome", "com.sec.android.app.sbrowser"),
            listOf("com.google.android.apps.messaging", "com.samsung.android.messaging"),
            listOf("com.spotify.music", "com.google.android.apps.youtube.music"),
        )
        return packages.map { choices -> choices.firstNotNullOfOrNull { pkg -> apps.firstOrNull { !it.isWork && it.packageName == pkg }?.id } }
    }

    private fun suggestedPins(apps: List<AppEntry>, dock: List<String?>): List<String> {
        val groups = listOf(
            listOf("com.samsung.android.calendar", "com.google.android.calendar"),
            listOf("com.sec.android.app.camera", "com.android.camera2", "com.google.android.GoogleCamera"),
            listOf("com.sec.android.gallery3d", "com.google.android.apps.photos"),
            listOf("com.sec.android.app.clockpackage", "com.google.android.deskclock"),
            listOf("com.google.android.gm", "com.samsung.android.email.provider"),
            listOf("com.google.android.apps.maps"),
            listOf("com.samsung.android.app.notes", "com.google.android.keep"),
            listOf("com.sec.android.app.myfiles", "com.google.android.documentsui"),
            listOf("com.android.settings"),
            listOf("com.sec.android.app.popupcalculator", "com.google.android.calculator"),
            listOf("com.android.vending"), listOf("com.google.android.youtube"),
            listOf("com.samsung.android.app.contacts", "com.google.android.contacts"),
            listOf("com.google.android.apps.docs"), listOf("com.google.android.apps.walletnfcrel"),
            listOf("com.sec.android.app.shealth"),
        )
        return groups.mapNotNull { choices -> choices.firstNotNullOfOrNull { pkg ->
            apps.firstOrNull { !it.isWork && it.packageName == pkg && it.id !in dock }?.id
        } }.distinct()
    }

    fun setPinned(id: String, pinned: Boolean) {
        if (statePayloadInvalid) return
        if (mutable.value.folders.any { id in it.appIds }) return
        mutable.update { old ->
            val enable = pinned && old.apps.any { it.id == id }
            old.copy(homeSlots = if (enable && id in old.leadingSlots) old.homeSlots else pinHomeApp(old.homeSlots, id,
                enable, old.widgetPlacements.flatMapTo(mutableSetOf()) { it.coveredIndices() }.filterTo(mutableSetOf()) { it >= 0 } + FocusPages.hiddenCells(old), old.homeAppRows),
                leadingSlots = if (enable) old.leadingSlots else old.leadingSlots.map { it?.takeUnless(id::equals) },
                canUndoEdit = false)
        }
        persist()
    }

    /** Setup's Home page: the ticked apps from [offered] go on Home, the unticked ones come off. See [homeSlotsForPicks]. */
    fun applyHomePicks(offered: List<String>, picked: Set<String>, firstRun: Boolean) {
        if (statePayloadInvalid) return
        mutable.update { old ->
            val away = old.folders.flatMapTo(mutableSetOf()) { it.appIds } + old.leadingSlots.filterNotNull()
            val installed = old.apps.mapTo(mutableSetOf()) { it.id }
            val blocked = old.widgetPlacements.flatMapTo(mutableSetOf()) { it.coveredIndices() }.filterTo(mutableSetOf()) { it >= 0 }
            old.copy(homeSlots = homeSlotsForPicks(old.homeSlots, offered, picked.filterTo(mutableSetOf()) { it in installed && it !in away }, blocked, old.homeAppRows, firstRun),
                leadingSlots = old.leadingSlots.map { if (it != null && it in offered && it !in picked) null else it }, canUndoEdit = false)
        }
        persist()
    }

    fun turnOnWork(userSerial: Long): Boolean = runCatching {
        val user = userManager.getUserForSerialNumber(userSerial) ?: return false
        if (userManager.getSerialNumberForUser(Process.myUserHandle()) == userSerial || user !in launcherApps.profiles) return false
        userManager.requestQuietModeEnabled(false, user).also { refresh() }
    }.getOrDefault(false)

    fun setDock(slot: Int, id: String?) {
        if (statePayloadInvalid) return
        if (slot !in mutable.value.dock.indices) return
        if (id != null && (isReservedFolderId(id) || mutable.value.folders.any { id in it.appIds })) return
        mutable.update { old -> old.copy(canUndoEdit = false,
            homeSlots = if (id == null) old.homeSlots else old.homeSlots.map { it?.takeUnless(id::equals) }.dropLastWhile { it == null },
            leadingSlots = if (id == null) old.leadingSlots else old.leadingSlots.map { it?.takeUnless(id::equals) },
            dock = trimmedDock(old.dock.mapIndexed { index, value ->
                when { index == slot -> id; value == id && id != null -> null; else -> value }
            })) }
        persist()
    }

    fun move(id: String, offset: Int) {
        val old = mutable.value
        val from = old.layout.indexOfShortcut(id) ?: return
        val page = homeCellPage(from)
        // Steps over cells in rows Home doesn't show.
        var target = from + offset
        val step = if (offset < 0) -1 else 1
        val range = if (page == -1) homeCellIndex(-1, 0)..homeCellIndex(-1, HOME_CELLS - 1) else 0..maxOf(old.homeSlots.lastIndex, from)
        while (target in range && target != from && !homeCellShown(target, old.editRowsOn(screen))) target += step
        applyDrop(id, DropTarget.Home(target.coerceIn(range)))
    }

    /** How many dock places the window now shown has (see [com.mccal.folio.dockCapacity]); set by the Home screen, not saved. */
    @Volatile var dockCapacity: Int = STANDARD_DOCK_SLOTS

    /**
     * Which screen Home is on now (set by the Home screen, not saved). Home's edits commit with that screen's app rows
     * ([editRowsOn]), the rows its live previews already use, so a drop or a resize lands where it was shown.
     */
    @Volatile var screen: LayoutScreen? = null

    fun applyDrop(id: String, target: DropTarget): Boolean {
        val old = mutable.value
        val folder = old.layout.folder(id)
        if (old.apps.none { it.id == id } && folder == null) return false
        if (target is DropTarget.Folder) return folder == null && addAppToFolder(target.id, id)
        if (folder != null && target !is DropTarget.Home) return false
        return commitLayout(dropApp(old.layout, id, target, old.editRowsOn(screen), dockCapacity))
    }

    fun createFolder(firstAppId: String, secondAppId: String, targetIndex: Int, title: String = "Folder"): String? {
        val installed = mutable.value.apps.mapTo(mutableSetOf(), AppEntry::id)
        if (firstAppId !in installed || secondAppId !in installed) return null
        val id = newFolderId()
        return id.takeIf { commitLayout(com.mccal.folio.createFolder(mutable.value.layout, FolderEntry(id, title, emptyList()),
            firstAppId, secondAppId, targetIndex)) }
    }
    fun renameFolder(folderId: String, title: String) = commitLayout(com.mccal.folio.renameFolder(mutable.value.layout, folderId, title))
    fun addAppToFolder(folderId: String, appId: String, index: Int? = null): Boolean {
        if (mutable.value.apps.none { it.id == appId }) return false
        return commitLayout(com.mccal.folio.addAppToFolder(mutable.value.layout, folderId, appId, index))
    }
    /** Several apps into one folder as a single change, so Undo takes them all back. Apps that aren't installed are left out. */
    fun addAppsToFolder(folderId: String, appIds: List<String>): Boolean {
        val installed = mutable.value.apps.mapTo(mutableSetOf()) { it.id }
        return commitLayout(com.mccal.folio.addAppsToFolder(mutable.value.layout, folderId, appIds.filter { it in installed }))
    }
    /**
     * What letting go of an app carried out of a folder does (LauncherScreen's finishDrag): onto a folder it goes in, anywhere else it
     * comes out there. Null when [source] isn't from a folder, or there is no [destination] (a cancel), so the drag ends as any other.
     */
    internal fun finishFolderCarry(source: DragRegion, destination: DropTarget?): Boolean? = when {
        source.folderId == null -> null
        destination is DropTarget.Folder -> addAppToFolder(destination.id, source.appId ?: "")
        destination != null && source.appId != null -> removeAppFromFolder(source.folderId, source.appId, destination)
        else -> null
    }
    fun removeAppFromFolder(folderId: String, appId: String, target: DropTarget) =
        commitLayout(com.mccal.folio.removeAppFromFolder(mutable.value.layout, folderId, appId, target, mutable.value.editRowsOn(screen), dockCapacity))
    fun moveFolderApp(folderId: String, appId: String, index: Int) =
        commitLayout(com.mccal.folio.moveFolderApp(mutable.value.layout, folderId, appId, index))
    fun sortFolderAlphabetically(folderId: String): Boolean {
        val folder = mutable.value.layout.folder(folderId) ?: return false
        val labels = mutable.value.apps.associate { it.id to it.label }
        val sorted = folder.appIds.sortedBy { labels[it]?.lowercase() ?: "" }
        return commitLayout(com.mccal.folio.reorderFolder(mutable.value.layout, folderId, sorted))
    }
    fun folder(id: String) = mutable.value.layout.folder(id)

    /**
     * [before] is the Home the user had when they chose to restore. It differs from the current state when the Market
     * has already taken this phone's packages off, and it is what Layout History and Undo should give back.
     *
     * [settings] is a backup's setup section ([SetupSection.state]): its settings go on in the same change as the
     * layout, so their Smart Stacks and Big Clock looks follow the widgets' new slot numbers. Null leaves settings alone.
     */
    fun applyImportedLayout(preview: LayoutImportPreview, before: LauncherState? = null, settings: JSONObject? = null): Boolean {
        // Over a damaged layout this is the way back (the notice's Restore): the basic Home shown in its place is
        // nothing to undo to or keep in Layout History.
        val recovering = statePayloadInvalid
        // Before this phone's apps are listed, a backup reads every app as missing; leaving the damaged state then would save an empty Home.
        if (recovering && !appsListed) return false
        val old = mutable.value
        val kept = before ?: old
        if (settings == null && !recovering && old.layout == preview.layout && old.compact == preview.compact && old.expanded == preview.expanded &&
            old.portrait == preview.portrait && old.labels == preview.labels && old.googleSearch == preview.googleSearch && old.verticalStatus == preview.verticalStatus &&
            old.appNames + preview.appNames == old.appNames && old.appIconStyles + preview.appIconStyles == old.appIconStyles &&
            old.iconActions + preview.iconActions == old.iconActions &&
            (preview.libraryOrganization == null || preview.libraryOrganization == old.libraryOrganization)) return false
        if (recovering) leaveDamagedLayout(restoring = true)
        // Saved even with Layout History off, like restoring a snapshot: an interrupted restore keeps the restored Home
        // and tells the user Layout History has the one from before, so it has to be there.
        else if (!old.loading) LayoutHistory.add(getApplication(), "Before restoring a backup", kept.layout)
        // The backup's widgets get slot numbers nothing here uses, so a stack or clock look kept for Undo stays on its own widget.
        val (restored, newSlots) = renumberRestoredWidgets(preview.layout,
            maxOf(nextWidgetSlot(), kept.widgetPlacements.maxOfOrNull { it.slot + 1 } ?: 0))
        val restoredSlots = restored.widgetPlacements.mapTo(mutableSetOf()) { it.slot }
        undoLayout = (kept.layout to restored).takeUnless { recovering }
        // A stack on a number the restored layout still uses can't stay on Home, but Undo brings it back whole.
        setAsideStacks = (restored to old.widgetStacks.filterKeys { it in restoredSlots }).takeUnless { recovering }
        undoImportSettings = UndoImportSettings(kept.compact, kept.expanded, kept.labels, kept.googleSearch, kept.verticalStatus, kept.portrait).takeUnless { recovering }
        // A restored name replaces the one on this phone; names this backup says nothing about are left alone.
        val names = old.appNames + preview.appNames
        val next = old.copy(appNames = names, appIconStyles = old.appIconStyles + preview.appIconStyles, iconActions = old.iconActions + preview.iconActions,
            libraryOrganization = preview.libraryOrganization ?: old.libraryOrganization, apps = old.apps.withAppNames(names),
            homeSlots = restored.slots, leadingSlots = restored.leadingSlots, dock = trimmedDock(restored.dock),
            // The hidden pages were numbers in the old layout; in a restored one they would hide other pages, so every page shows.
            hiddenPages = emptySet(),
            widgetPlacements = restored.widgetPlacements, folders = restored.folders,
            widgetRestores = restored.widgetRestores, compact = preview.compact, expanded = preview.expanded, portrait = preview.portrait,
            // Kept for Undo, except on a number a restored widget still uses (only an old overflow widget keeps its number).
            widgetStacks = WidgetStacks.prune(old.widgetStacks, old.widgetPlacements.map { it.slot }.toSet() - restoredSlots),
            // A backup carries no clock styles, so a style only stays where the same Big Clock is still in the same slot, and
            // follows that clock to its new number; a clock that lands where another widget was does not inherit that look.
            bigClockStyles = old.bigClockStyles.filterKeys { slot ->
                old.widgetPlacements.any { it.slot == slot && it.id == BIG_CLOCK_WIDGET } &&
                    preview.layout.widgetPlacements.any { it.slot == slot && it.id == BIG_CLOCK_WIDGET } }
                .let { same -> same + same.mapNotNull { (slot, style) -> newSlots[slot]?.let { it to style } } },
            labels = preview.labels, googleSearch = preview.googleSearch, verticalStatus = preview.verticalStatus,
            // The backup brings its own presets and Side Bar, so what Full-Width Home remembered no longer applies.
            fullWidthRestore = emptyMap(), error = old.error.takeUnless { recovering },
            // A full restore changed settings, theme and wallpaper too, which Home's own Undo can't put back: its Undo is
            // the one on the restore's message ([undoRestore]), and Layout History keeps the Home from before.
            editRevision = old.editRevision + 1, canUndoEdit = !recovering && settings == null)
        // Checked before anything here changed (decodeSetup), so this only fails on a file damaged in a way no check
        // foresaw; then nothing changes at all, as for any other unreadable backup.
        val final = settings?.let { withRestoredSettings(next, it, newSlots) } ?: next
        // A backup's settings can change what Home's layout is compared by (the page count), so Undo is told the layout
        // Home really shows now; otherwise it would see a different Home and quietly leave the layout restored.
        if (!recovering && final.layout != restored) {
            undoLayout = kept.layout to final.layout
            setAsideStacks = setAsideStacks?.let { final.layout to it.second }
        }
        mutable.value = final
        persist()
        // Restored Focus schedules need their alarms now, not at the next start.
        if (settings != null) FocusScheduler.schedule(getApplication(), final.focusModes)
        return true
    }

    /** A restore's settings still waiting behind a theme; Undo cancels it, so they don't go back on after it. */
    private var settling: kotlinx.coroutines.Job? = null

    /**
     * Puts a restore's [settings] (a setup section's state) back over what its Market packages changed as they went
     * back on. Queued behind any theme a package is still applying, since themes go through the same lock in order.
     */
    fun settleRestoredSettings(settings: JSONObject) {
        settling = viewModelScope.launch { themeLock.withLock {
            updateSettings(soon = false) { withRestoredSettingsKeepingSlots(it, settings) }
            FocusScheduler.schedule(getApplication(), mutable.value.focusModes)
        } }
    }

    /**
     * Puts back what a full restore replaced: the layout through Undo (so widgets keep their bindings), then every setting
     * [before] had. Used by the restore's Undo, and to put things back when a later step of a restore fails. Returns
     * whether the layout went back too; it can't once Home has changed since the restore (an app installed).
     */
    fun undoRestore(before: LauncherState): Boolean {
        if (statePayloadInvalid) return false
        settling?.cancel()
        settling = null
        val layoutBack = undoEdit(offered = false)
        // Redo would bring back the restored layout alone, without the settings that came with it.
        if (layoutBack) redoPair = null
        updateSettings(soon = false) { withSettingsOf(it, before) }
        FocusScheduler.schedule(getApplication(), mutable.value.focusModes)
        return layoutBack
    }

    fun moveWidget(from: Int, to: Int): Boolean {
        val target = mutable.value.layout.placement(to) ?: return false
        return moveWidgetTo(from, target.page * HOME_CELLS + target.row * GRID_COLUMNS + target.column)
    }
    fun moveWidgetTo(slot: Int, index: Int) = mutable.value.let { commitLayout(moveWidgetMakingRoom(it.layout, slot, index, it.editRowsOn(screen))) }
    fun placeWidgetFreely(slot: Int, column: Float, row: Float) = commitLayout(placeWidgetFreely(mutable.value.layout, slot, column, row))
    fun resizeWidget(slot: Int, spanX: Int, spanY: Int) = mutable.value.let { commitLayout(resizeWidgetMakingRoom(it.layout, slot, spanX, spanY, it.editRowsOn(screen))) }
    fun placeWidget(placement: WidgetPlacement) = commitLayout(placeWidget(mutable.value.layout, placement))
    fun placement(slot: Int) = mutable.value.layout.placement(slot)
    // Never reuse a slot number that a (possibly undoable) stack still refers to.
    // A slot that still has a stack or a Big Clock style (the widget may only have been removed, and removal is undoable) is
    // not handed to a new widget, which would otherwise inherit the old one's look.
    fun nextWidgetSlot() = maxOf(mutable.value.widgetPlacements.maxOfOrNull { it.slot } ?: -1,
        mutable.value.widgetStacks.keys.maxOrNull() ?: -1, mutable.value.bigClockStyles.keys.maxOrNull() ?: -1) + 1

    fun stackCards(slot: Int): List<Int> = mutable.value.layout.placement(slot)
        ?.let { WidgetStacks.cards(it.id, mutable.value.widgetStacks[slot]) }.orEmpty()

    /** Adds a bound (or built-in) widget behind the widget at [slot]. */
    fun addToStack(slot: Int, id: Int): Boolean {
        if (statePayloadInvalid) return false
        val placement = mutable.value.layout.placement(slot) ?: return false
        mutable.update { it.copy(widgetStacks = it.widgetStacks + (slot to WidgetStacks.add(it.widgetStacks[slot], placement.id, id))) }
        persist()
        return true
    }

    fun removeFromStack(slot: Int, id: Int) = rearrangeStack(slot) { primary, extras -> WidgetStacks.remove(primary, extras, id) }
    fun showFirstInStack(slot: Int, id: Int) = rearrangeStack(slot) { primary, extras -> WidgetStacks.showFirst(primary, extras, id) }

    private fun rearrangeStack(slot: Int, change: (Int, List<Int>) -> Pair<Int, List<Int>>?): Boolean {
        if (statePayloadInvalid) return false
        val old = mutable.value
        val placement = old.layout.placement(slot) ?: return false
        val (primary, extras) = change(placement.id, old.widgetStacks[slot].orEmpty()) ?: return false
        // Changing which widget a placement shows isn't itself undoable, but it must not take an earlier Undo with it:
        // the removal before it still has bindings waiting on that Undo. So the new id goes into both sides of the Undo.
        val pending = undoLayout.takeIf { old.canUndoEdit && it?.second == old.layout }
        fun HomeLayout.withPrimary() = copy(widgetPlacements = widgetPlacements.map { if (it.slot == slot) it.copy(id = primary) else it })
        val next = old.copy(
            widgetPlacements = old.widgetPlacements.map { if (it.slot == slot) it.copy(id = primary) else it },
            widgetStacks = if (extras.isEmpty()) old.widgetStacks - slot else old.widgetStacks + (slot to extras),
            canUndoEdit = pending != null, editRevision = old.editRevision + 1)
        if (pending != null) {
            val swapped = pending.first.withPrimary() to next.layout
            setAsideStacks = setAsideStacks?.takeIf { it.first == pending.second }?.let { next.layout to it.second }
            undoLayout = swapped
        } else {
            undoLayout = null
            undoImportSettings = null
        }
        mutable.value = next
        persist()
        return true
    }

    fun setStackRotate(value: Boolean) = updateSettings(soon = false) { it.copy(stackRotate = value) }
    fun setRailActivities(value: Boolean) = updateSettings(soon = false) { it.copy(railActivities = value) }
    /** The look before the last theme was applied, so Undo can put it back. */
    var themeUndo: FolioTheme? = null
        private set
    /** Applying and undoing a theme go one after another, in the order they were asked, even though each looks up icon packs off the main thread first. */
    private val themeLock = kotlinx.coroutines.sync.Mutex()
    fun applyTheme(theme: FolioTheme) {
        themeUndo = FolioTheme.of(mutable.value, "Previous")
        viewModelScope.launch { themeLock.withLock { val packs = installedPackNames(); updateSettings(soon = false) { it.withTheme(theme, packs) } } }
    }
    fun undoTheme() { themeUndo?.let { previous -> themeUndo = null
        viewModelScope.launch { themeLock.withLock { val packs = installedPackNames(); updateSettings(soon = false) { it.withTheme(previous, packs) } } } } }
    /** The icon packs on this phone, asked of Android off the main thread. */
    private suspend fun installedPackNames() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        IconPacks.installed(getApplication()).mapTo(mutableSetOf()) { it.packageName }
    }
    fun setPageStyle(page: Int, style: PageStyle) = updateSettings(soon = false) {
        it.copy(pageStyles = if (style.isDefault) it.pageStyles - page else it.pageStyles + (page to style))
    }
    fun toggleStackApp(anchor: String, app: String) = updateSettings(soon = false) { it.copy(iconStacks = IconStacks.toggle(it.iconStacks, anchor, app)) }
    fun setAddNewAppsToHome(value: Boolean) = updateSettings(soon = false) { it.copy(addNewAppsToHome = value) }
    fun setLayoutHistory(value: Boolean) = updateSettings(soon = false) { it.copy(layoutHistory = value) }
    fun setDockRecentDots(value: Boolean) = updateSettings(soon = false) { it.copy(dockRecentDots = value) }

    /** Saves the current Home to Layout History when it's on (or always, when [force] is set). */
    fun saveLayoutSnapshot(reason: String, force: Boolean = false) {
        val s = mutable.value
        if ((s.layoutHistory || force) && !s.loading && !statePayloadInvalid) LayoutHistory.add(getApplication(), reason, s.layout)
    }

    /**
     * Restores a Layout History snapshot: the current Home is saved first, apps that are no longer installed and
     * widgets Android no longer has are left out, and Undo is offered like any other layout change.
     */
    fun restoreLayoutSnapshot(snapshot: LayoutSnapshot): Boolean {
        if (mutable.value.loading || FocusPages.isLocked(mutable.value)) return false
        // Over a damaged layout this is the way back, like a restored backup (see applyImportedLayout).
        val recovering = statePayloadInvalid
        saveLayoutSnapshot("Before restoring", force = true)
        val old = mutable.value
        val before = snapshot.layout
        val manager = android.appwidget.AppWidgetManager.getInstance(getApplication())
        val widgets = before.widgetPlacements.filter { it.id < 0 || runCatching { manager.getAppWidgetInfo(it.id) != null }.getOrDefault(false) }
        // Same rules as a refresh: only apps from profiles Android can see right now count as removed (a paused work
        // profile's apps stay), and folders are dissolved properly, so a restored layout always loads again.
        val savedIds = before.slots.filterNotNull() + before.leadingSlots.filterNotNull() + before.dock.filterNotNull() + before.folders.flatMap { it.appIds }
        val removed = removedAppIds(savedIds, old.apps.mapTo(mutableSetOf(), AppEntry::id),
            old.profiles.filter { it.available }.mapTo(mutableSetOf(), AppProfile::userSerial), emptySet(), emptySet(),
            userManager.getSerialNumberForUser(Process.myUserHandle()))
        val next = reconcileFolders(before.copy(widgetPlacements = widgets), removed)
        if (!recovering && old.layout == next) return false
        if (recovering) leaveDamagedLayout(restoring = true)
        undoLayout = (old.layout to next).takeUnless { recovering }
        undoImportSettings = null
        mutable.value = old.copy(homeSlots = next.slots, leadingSlots = next.leadingSlots, dock = trimmedDock(next.dock),
            widgetPlacements = next.widgetPlacements, folders = next.folders, widgetRestores = next.widgetRestores, minPages = next.minPages,
            // Only stacks of the restored widgets: a snapshot widget landing in a reused slot mustn't inherit another stack.
            widgetStacks = WidgetStacks.prune(old.widgetStacks, next.widgetPlacements.map { it.slot }.toSet()),
            bigClockStyles = old.bigClockStyles.filterKeys { slot -> slot in next.widgetPlacements.map { it.slot }.toSet() },
            error = old.error.takeUnless { recovering }, editRevision = old.editRevision + 1, canUndoEdit = !recovering)
        persist()
        return true
    }
    /**
     * Turns a Focus on (or all off with null) and applies it to Android. By hand, a trigger that holds won't undo it until something
     * changes, and a Focus turned off while its schedule covers now stays off until that window ends (see FocusDismissals).
     */
    fun setFocus(id: String?, byHand: Boolean = true) {
        if (byHand) {
            FocusDismissals.record(getApplication(), mutable.value.focusModes, mutable.value.activeFocus, id)
            val before = mutable.value.activeFocus
            triggerState = if (id == null) FocusTriggers.onTurnedOffByHand(mutable.value.focusModes, triggerState, before) else FocusTriggers.onTurnedOnByHand(triggerState)
            focusReasonState.value = null
            rememberTriggerState()
        }
        applyFocus(id)
    }
    private fun applyFocus(id: String?) {
        updateSettings(soon = false) { it.copy(activeFocus = id?.takeIf { f -> it.focusModes.any { m -> m.id == f } }) }
        val state = mutable.value
        FocusController.apply(getApplication(), state.focusModes, state.focusModes.firstOrNull { it.id == state.activeFocus })
    }
    // What turned the Focus on survives the app being closed, so a Focus a trigger turned on is still turned off when the trigger ends.
    private var triggerState = FocusTriggerState(
        byTrigger = triggerPrefs().getString("trigger_by", null),
        reason = FocusReason.entries.firstOrNull { it.key == triggerPrefs().getString("trigger_reason", null) },
        // A Focus turned off by hand while its trigger held stays off after the app is closed too, until its signals change.
        suppressed = FocusTriggers.decodeSuppressed(triggerPrefs().getString("trigger_suppressed", null)))
    private fun triggerPrefs() = getApplication<android.app.Application>().getSharedPreferences("focus_rules", 0)
    private fun rememberTriggerState() = triggerPrefs().edit().putString("trigger_by", triggerState.byTrigger).putString("trigger_reason", triggerState.reason?.key)
        .putString("trigger_suppressed", FocusTriggers.encodeSuppressed(triggerState.suppressed)).apply()
    private val focusReasonState = kotlinx.coroutines.flow.MutableStateFlow<FocusReason?>(triggerState.reason)
    /** Why the Focus that is on turned on by itself (unfolded, charging, headphones), or null when it was turned on by hand. */
    val focusReason: kotlinx.coroutines.flow.StateFlow<FocusReason?> get() = focusReasonState
    /** The phone's folding, charging or headphones changed: turns a Focus on or off by its triggers (see [FocusTriggers]). */
    fun onFocusSignals(signals: FocusSignals) {
        val state = mutable.value
        val result = FocusTriggers.onSignals(state.focusModes, state.activeFocus, triggerState, signals)
        triggerState = result.state
        focusReasonState.value = result.state.reason
        rememberTriggerState()
        if (result.changed) {
            applyFocus(result.active)
            // Say what just happened, in Home's island, so a Focus turning itself on never feels like magic. Nothing is shown
            // (not even a toast) when Home is not on screen: the person is somewhere else and the Focus list says why.
            val app = getApplication<android.app.Application>()
            val on = state.focusModes.firstOrNull { it.id == result.active }
            val text = if (on != null) app.getString(R.string.focus_island_on, on.name, result.state.reason?.let { app.getString(it.label(on)) }.orEmpty())
                else state.focusModes.firstOrNull { it.id == state.activeFocus }?.let { app.getString(R.string.focus_island_off, it.name) }
            if (text != null) IslandEvents.notice(app, text, toastFallback = false)
        }
    }
    fun updateFocusMode(mode: FocusMode) {
        updateSettings(soon = false) { it.copy(focusModes = FocusModes.update(it.focusModes, mode)) }
        FocusScheduler.schedule(getApplication(), mutable.value.focusModes)
        if (mutable.value.activeFocus == mode.id) FocusController.apply(getApplication(), mutable.value.focusModes, mode)
    }
    /** Clears the Focus if its Do Not Disturb rule was turned off in Android (Quick Settings, a schedule…). */
    fun syncFocus() {
        val state = mutable.value
        val active = state.focusModes.firstOrNull { it.id == state.activeFocus } ?: return
        if (FocusController.isOnInAndroid(getApplication(), active) == false) {
            // Turned off in Android: count it as turned off by hand, so its schedule doesn't switch it back on.
            FocusDismissals.record(getApplication(), state.focusModes, state.activeFocus, null)
            updateSettings(soon = false) { it.copy(activeFocus = null) }
        }
    }
    fun setLeftPage(value: String) = updateSettings(soon = false) { it.copy(leftPage = value) }
    fun setTodaySuggestions(value: Boolean) = updateSettings(soon = false) { it.copy(todaySuggestions = value) }
    fun setTodayUnfolded(value: String) = updateSettings(soon = false) { it.copy(todayUnfolded = value) }
    fun setUnfoldedSeamlessGap(value: Boolean) = updateSettings(soon = false) { it.copy(unfoldedSeamlessGap = value) }
    fun setSystemWallpaper(value: Boolean) = updateSettings(soon = false) { it.copy(systemWallpaper = value) }
    fun setHomeInk(value: String) = updateSettings(soon = false) { it.copy(homeInk = value) }
    fun setTintedGlass(value: Boolean) = updateSettings(soon = false) { it.copy(tintedGlass = value) }
    /** One slider for both: all the way to Clear turns tinting off. */
    fun setGlassTint(value: Float) = updateSettings(soon = true) { it.copy(tintedGlass = value > .01f, glassTint = if (value > .01f) value.coerceIn(0f, 1f) else it.glassTint) }
    fun setReduceTransparency(value: Boolean) = updateSettings(soon = false) { it.copy(reduceTransparency = value) }
    fun setStrongerLabels(value: Boolean) = updateSettings(soon = false) { it.copy(strongerLabels = value) }
    fun setFollowBatterySaver(value: Boolean) = updateSettings(soon = false) { it.copy(followBatterySaver = value) }
    fun setRoundedCorners(value: Boolean) = updateSettings(soon = false) { it.copy(roundedCorners = value) }
    fun setCornerRadius(value: Float) = updateSettings(soon = true) { it.copy(cornerRadius = value.coerceIn(16f, 72f)) }
    fun setWidgetGlass(value: Float) = updateSettings(soon = true) { it.copy(widgetGlass = value.coerceIn(0f, 1f)) }
    fun setFolderColumns(value: Int) = updateSettings(soon = false) { it.copy(folderColumns = value.takeIf { v -> v in setOf(0, 3, 4) } ?: 0) }
    fun setFolderBackground(value: FolderBackground) = updateSettings(soon = false) { it.copy(folderBackground = value) }
    fun setLabelSize(value: LabelSize) = updateSettings(soon = false) { it.copy(labelSize = value) }
    fun setExperienceProfile(profile: ExperienceProfile) = updateSettings(soon = false) { it.withProfile(profile) }
    /**
     * Simple Mode on, in [style] with [apps] (worked out off the main thread) on its Home: the one way in, for Settings
     * and for setup. Home and the settings Simple changes are written to disk first ([SimpleRestoreStore]), and Simple
     * turns on only once they are, so leaving can always put them back.
     */
    internal fun turnOnSimple(style: SimpleStyle = SimpleStyle.LIST, apps: () -> List<String>) {
        if (statePayloadInvalid || mutable.value.simple != null) return
        val store = SimpleRestoreStore.of(getApplication())
        viewModelScope.launch {
            val chosen = withContext(Dispatchers.IO) { apps() }
            // The saved copy must be exactly what Simple replaces: if Home or those settings changed while it was being
            // written (a refresh can land then), it is written again.
            repeat(3) {
                val before = SimpleRestore.of(mutable.value)
                if (!withContext(Dispatchers.IO) { store.save(before) }) return@launch
                if (mutable.value.simple == null && SimpleRestore.of(mutable.value) == before) {
                    SimpleQuiet.active = true
                    updateSettings(soon = false) { it.turnedSimple(chosen, style) }
                    return@launch
                }
            }
            // Simple didn't turn on, so no copy may be left: its being on disk is what says Simple is on at a start.
            if (mutable.value.simple == null) withContext(Dispatchers.IO) { store.clear() }
        }
    }
    /** Simple Mode off: the settings it changed come back; a Home from before Simple that differs goes to Layout History. */
    internal fun leaveSimple() {
        val now = mutable.value
        if (statePayloadInvalid || now.simple == null) return
        val store = SimpleRestoreStore.of(getApplication())
        val restore = store.load()
        restore?.homeToKeep(now)?.let { LayoutHistory.add(getApplication(), SIMPLE_HISTORY_REASON, it) }
        updateSettings(soon = false) { it.leftSimple(restore) }
        store.clear()
        SimpleQuiet.active = false
        SimpleQuiet.allSettings.value = false
    }
    /** The helper's changes to Simple Home: its apps, style and text size. Nothing while Simple is off. */
    internal fun setSimpleSetup(setup: SimpleSetup) = updateSettings(soon = false) { if (it.simple == null) it else it.copy(simple = setup.sanitized()) }
    /** Setup's first question: where you are coming from (see [StartingPoint]). */
    internal fun setStartingPoint(point: StartingPoint) = updateSettings(soon = false) { it.withStartingPoint(point) }
    fun setHoldDelay(value: HoldDelay) = updateSettings(soon = false) { it.copy(holdDelay = value) }
    fun setMotionSpeed(value: MotionSpeed) = updateSettings(soon = false) { it.copy(motionSpeed = value) }
    fun setPageEffect(value: PageEffect) = updateSettings(soon = false) { it.withPageEffect(value) }
    fun setPageEffectOn(on: Boolean) = updateSettings(soon = false) { it.withPageEffectOn(on) }
    /** A package installed an effect (or an update replaced it): one entry per package id. */
    fun addPackagedEffect(effect: PackagedPageEffect) = updateSettings(soon = false) { s ->
        s.copy(packagedEffects = s.packagedEffects.filterNot { it.id == effect.id } + effect)
    }
    fun removePackagedEffect(id: String) = updateSettings(soon = false) { it.withoutPackagedEffect(id) }
    fun setPackagedEffect(id: String) = updateSettings(soon = false) { it.withPackagedEffect(id) }
    /** The person read the warning that this effect may pulse or flash and turned it on anyway. */
    fun confirmOscillatingEffect(id: String) = updateSettings(soon = false) { it.withOscillationOk(id).withPackagedEffect(id) }
    fun setGlassOutline(value: Float) = updateSettings(soon = true) { it.copy(glassOutline = value.coerceIn(0f, 1f)) }
    /** One tap for the whole glass look: widgets and Side Bar together. */
    fun setGlassPreset(frost: Float) = updateSettings(soon = false) {
        it.copy(widgetGlass = frost, statusStyle = it.statusStyle.copy(railGlass = frost)) }
    fun setDimWallpaperDark(value: Boolean) = updateSettings(soon = false) { it.copy(dimWallpaperDark = value) }
    fun setHomeScrim(value: Boolean) = updateSettings(soon = false) { it.copy(homeScrim = value) }
    /** Saved soon rather than at once: its sliders send a value for every step of a drag. */
    fun setLiquidGlass(value: LiquidGlass) = updateSettings(soon = true) { it.copy(liquidGlass = value) }
    fun setIconTintFromWallpaper(value: Boolean) = updateSettings(soon = false) { it.copy(iconTintFromWallpaper = value) }
    fun setTintNotifications(value: Boolean) = updateSettings(soon = false) { it.copy(tintNotifications = value) }
    fun setTintMedia(value: Boolean) = updateSettings(soon = false) { it.copy(tintMedia = value) }
    fun setDockMagnify(value: Boolean) = updateSettings(soon = false) { it.copy(dockMagnify = value) }
    fun setAppPanels(value: Boolean) = updateSettings(soon = false) { it.copy(appPanels = value) }
    fun setHaptics(value: Boolean) = updateSettings(soon = false) { it.copy(haptics = value) }
    fun setHapticSurface(surface: HapticSurface, on: Boolean) = updateSettings(soon = false) {
        it.copy(hapticOff = if (on) it.hapticOff - surface else it.hapticOff + surface) }
    fun setLockCover(value: Boolean) = updateSettings(soon = false) { it.copy(lockCover = value) }
    fun setTweakOptions(tweakId: String, values: Map<String, String>) =
        updateSettings(soon = false) { it.copy(tweakOptions = TweakOptions.replace(it.tweakOptions, tweakId, values)) }
    fun setTweakOption(tweakId: String, optionId: String, value: String) =
        updateSettings(soon = false) { it.copy(tweakOptions = TweakOptions.set(it.tweakOptions, tweakId, optionId, value)) }
    /** Several options of one tweak in one save, so an edit with a Done button is kept whole or not at all. */
    fun changeTweakOptions(tweakId: String, changes: Map<String, String>) = updateSettings(soon = false) {
        it.copy(tweakOptions = TweakOptions.change(it.tweakOptions, tweakId, changes))
    }
    fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) =
        updateSettings(soon = false) { it.copy(featureScopes = FeatureScopes.set(it.featureScopes, id, screen, value)) }
    /** Tweak Library "Get": adds the tweak to Settings and turns it on. */
    internal fun installTweak(feature: TweakFeature) {
        updateSettings(soon = false) { it.copy(installedTweaks = it.installedTweaks + feature.id) }
        feature.set(this, true)
    }

    /** "Remove": turns the tweak off, clears its per-screen settings and takes it out of Settings. */
    internal fun removeTweak(feature: TweakFeature) {
        feature.set(this, false)
        updateSettings(soon = false) { it.copy(installedTweaks = it.installedTweaks - feature.id, featureScopes = it.featureScopes - feature.id, tweakOptions = it.tweakOptions - feature.id) }
    }

    /** "Reset": every setting on the tweak's page goes back to how it came. Whether it is on stays. */
    internal fun resetTweak(feature: TweakFeature) {
        updateSettings(soon = false) { it.withTweakReset(feature.id) }
        // The rest of Duet's page keeps its settings beside the fold code, not in the saved Home.
        if (feature.id == DUET_ID) {
            CrackgateOwner.stop()
            val prefs = FoldMotionOptions.prefs(getApplication())
            FoldMotionOptions.write(prefs, FoldMotionOptions())
            HingeDetentOptions.write(prefs, HingeDetentOptions())
            DualFoldOptions.write(prefs, DualFoldOptions())
        }
    }
    fun setNotificationAppRow(value: Boolean) = updateSettings(soon = false) { it.copy(notificationAppRow = value) }
    fun setPageScrub(value: Boolean) = updateSettings(soon = false) { it.copy(pageScrub = value) }
    fun setReduceMotion(value: Boolean) = updateSettings(soon = false) { it.copy(reduceMotion = value) }
    fun setWallpaperMotion(value: Boolean) = updateSettings(soon = false) { it.copy(wallpaperMotion = value) }
    fun setLiveIcons(value: Boolean) = updateSettings(soon = false) { it.copy(liveIcons = value) }
    fun setLiveIconLook(value: String) = updateSettings(soon = false) { it.copy(liveIcons = true, liveIconLook = value) }
    fun setTriggerAction(trigger: FolioTrigger, action: FolioAction) {
        updateSettings(soon = false) {
            it.copy(triggerActions = if (action == FolioAction.NONE) it.triggerActions - trigger.name else it.triggerActions + (trigger.name to action.name))
        }
        if (trigger.fold != null) IslandEvents.foldActionsChanged(FolioTrigger.entries.any { it.fold != null && it.name in mutable.value.triggerActions })
    }
    fun addTodayWidget(id: Int, size: TodaySize): Boolean {
        if (statePayloadInvalid) return false
        updateSettings(soon = false) { it.copy(todayWidgets = TodayWidgets.add(it.todayWidgets, TodayWidget(id, size))) }
        return true
    }
    fun removeTodayWidget(id: Int) = updateSettings(soon = false) { it.copy(todayWidgets = TodayWidgets.remove(it.todayWidgets, id)) }
    fun moveTodayWidget(id: Int, delta: Int) = updateSettings(soon = false) { it.copy(todayWidgets = TodayWidgets.move(it.todayWidgets, id, delta)) }
    fun removePlacement(source: DropTarget) = commitLayout(removePlacement(mutable.value.layout, source))
    /** Arranges Home's first page and dock like iPhone's with the matching installed apps (undoable). */
    fun arrangeLikeIPhone(): Boolean {
        saveLayoutSnapshot("Before Arrange Like iPhone")
        val state = mutable.value
        return commitLayout(arrangeLikeIPhone(state.layout, resolveIPhoneApps(getApplication(), state.apps, state.messagesApp), state.homeAppRows))
    }
    private fun commitLayout(requested: HomeLayout): Boolean {
        if (statePayloadInvalid) return false
        // The dock is as big as what is in it (four at least), so a place left empty at its end closes.
        val next = requested.copy(dock = trimmedDock(requested.dock))
        // A Focus limiting Home pages, or a page the person hid, locks editing: Home shows a filtered copy, so its positions aren't the real ones.
        if (FocusPages.isLocked(mutable.value)) return false
        val old = mutable.value
        if (old.layout == next) return false
        undoLayout = old.layout to next
        redoPair = null
        undoImportSettings = null
        pageSideUndo = null
        mutable.value = old.copy(homeSlots = next.slots, leadingSlots = next.leadingSlots, dock = next.dock,
            widgetPlacements = next.widgetPlacements, folders = next.folders,
            widgetRestores = next.widgetRestores,
            // Keep stacks of the undoable previous layout too, so undoing a removal brings the whole stack back.
            widgetStacks = WidgetStacks.prune(old.widgetStacks, (next.widgetPlacements + old.widgetPlacements).map { it.slot }.toSet()),
            bigClockStyles = old.bigClockStyles.filterKeys { slot -> slot in (next.widgetPlacements + old.widgetPlacements).map { it.slot }.toSet() },
            editRevision = old.editRevision + 1, canUndoEdit = true)
        persist()
        return true
    }

    fun undoEdit(): Boolean = undoEdit(offered = true)

    /** [offered]: only while Home offers Undo. A full restore's Undo ([undoRestore]) isn't offered on Home, but still undoes. */
    private fun undoEdit(offered: Boolean): Boolean {
        val (before, after) = undoLayout ?: return false
        val old = mutable.value
        if ((offered && !old.canUndoEdit) || old.layout != after) return false
        val installed = (old.apps.map { it.id } + before.folders.map { it.id }).toSet()
        val settings = undoImportSettings
        val side = pageSideUndo?.takeIf { it.third == after }?.first
        mutable.value = old.copy(homeSlots = reconcileHomeSlots(before.slots, installed),
            pageStyles = side?.pageStyles ?: old.pageStyles, hiddenPages = side?.hiddenPages ?: old.hiddenPages, focusModes = side?.focusModes ?: old.focusModes,
            leadingSlots = before.leadingSlots.map { it?.takeIf(installed::contains) },
            dock = trimmedDock(dockWithoutAll(before.dock) { it !in installed }), widgetPlacements = before.widgetPlacements, folders = before.folders,
            widgetStacks = WidgetStacks.prune(old.widgetStacks + stacksForUndo(), before.widgetPlacements.map { it.slot }.toSet()),
            bigClockStyles = old.bigClockStyles.filterKeys { slot -> slot in before.widgetPlacements.map { it.slot }.toSet() },
            widgetRestores = before.widgetRestores, compact = settings?.compact ?: old.compact,
            expanded = settings?.expanded ?: old.expanded, portrait = if (settings != null) settings.portrait else old.portrait, labels = settings?.labels ?: old.labels,
            googleSearch = settings?.googleSearch ?: old.googleSearch, verticalStatus = settings?.verticalStatus ?: old.verticalStatus,
            canUndoEdit = false,
            editRevision = old.editRevision + 1)
        undoLayout = null
        undoImportSettings = null
        setAsideStacks = null
        // A page edit has no Redo: putting it back would need the page data again, and a hide changes no cell at all.
        redoPair = if (side == null) mutable.value.layout to after else null
        pageSideUndo = null
        persist()
        return true
    }

    /** Whether Redo has something to put back: only while Home still shows the layout Undo left, so any later edit ends it. */
    fun canRedoEdit(layout: HomeLayout): Boolean = redoPair?.first == layout

    /** Puts back what Undo just took away, as one more edit (so Undo works on it again). */
    fun redoEdit(): Boolean {
        val (now, undone) = redoPair ?: return false
        if (mutable.value.layout != now) return false
        return commitLayout(undone)
    }
    fun setLabels(value: Boolean) { if (statePayloadInvalid) return; undoLayout = null; undoImportSettings = null; mutable.update { it.copy(labels = value, canUndoEdit = false) }; persist() }
    /** Adds an empty Home page after the last one; returns its index. */
    fun addPage(): Int { if (statePayloadInvalid || FocusPages.lockingFocus(state.value) != null) return -1; val next = state.value.layout.pageCount
        if (next >= 20) return -1
        undoLayout = null; mutable.update { it.copy(minPages = (next + 1).coerceAtMost(20), canUndoEdit = false) }; persist(); return next }
    /** Removes the last page when it has no apps or widgets. Like [addPage] it works on the real pages, so hidden pages do not block it. */
    fun removeLastEmptyPage(): Boolean { if (statePayloadInvalid || FocusPages.lockingFocus(state.value) != null) return false; val s = state.value
        if (s.homePages <= 1 || s.layout.contentPageCount >= s.homePages) return false
        // Never leave Home with every page hidden: the empty last page may be the only one showing.
        if ((0 until s.homePages - 1).all { it in s.hiddenPages }) return false
        // The removed page takes its hidden flag and page look with it, so a page added later does not inherit them.
        val left = s.homePages - 1
        undoLayout = null; mutable.update { it.copy(minPages = maxOf(1, left), hiddenPages = it.hiddenPages.filter { p -> p < left }.toSet(),
            pageStyles = it.pageStyles.filterKeys { p -> p < left }, canUndoEdit = false) }; persist(); return true }

    /**
     * Drops the Home pages with nothing on them, as editing ends (iOS does the same); later pages move down and everything holding a
     * page number follows its page. Returns what was done, so the screen can keep the page it was on, or null when nothing changed.
     * Like [addPage] it ends Undo: Undo puts back cells, not the page count and page side, so it could not put this back whole.
     */
    internal fun dropEmptyPages(): PagePrune? {
        if (statePayloadInvalid) return null
        val old = mutable.value
        if (FocusPages.lockingFocus(old) != null) return null
        val prune = HomePages.pruneEmptyPages(old.layout, PageSide(old.pageStyles, old.hiddenPages, old.focusModes)) ?: return null
        undoLayout = null; redoPair = null; undoImportSettings = null; pageSideUndo = null; lastMoveOrder = null
        mutable.value = old.copy(homeSlots = prune.layout.slots, widgetPlacements = prune.layout.widgetPlacements,
            minPages = prune.layout.minPages, pageStyles = prune.side.pageStyles, hiddenPages = prune.side.hiddenPages,
            focusModes = prune.side.focusModes, editRevision = old.editRevision + 1, canUndoEdit = false)
        persist()
        return prune
    }

    /**
     * Moves Home page [from] to place [to] (the Page overview's drag, or a TalkBack move). Every holder of a page number follows the
     * page: widgets, page looks, the hidden set and each Focus's pages. Returns the order (`order[new] = old`) so the screen can
     * carry the page each display rested on, or null when nothing moved. One Undo puts all of it back.
     */
    fun movePage(from: Int, to: Int): List<Int>? {
        val old = mutable.value
        if (FocusPages.lockingFocus(old) != null) return null
        val order = HomePages.moveOrder(old.layout.pageCount, from, to)
        if (HomePages.isIdentity(order)) return null
        val side = PageSide(HomePages.remapPageMap(old.pageStyles, order), HomePages.remapPages(old.hiddenPages, order),
            old.focusModes.map { HomePages.remapFocus(it, order) })
        return order.takeIf { commitPages(HomePages.reorder(old.layout, order), side) }?.also { lastMoveOrder = it }
    }

    /** The page order that [undoEdit] is about to apply when the last step was a page move, so the screen can follow the page it was on. */
    fun undoPageOrder(): List<Int>? = lastMoveOrder?.takeIf { pageSideUndo?.third == mutable.value.layout }?.let(HomePages::inverse)

    /** Hides or shows Home page [page]. Its apps stay where they are. The last page showing cannot be hidden. */
    fun setPageHidden(page: Int, hide: Boolean): Boolean {
        val old = mutable.value
        if (FocusPages.lockingFocus(old) != null) return false
        val hidden = HomePages.withHidden(old.hiddenPages, old.layout.pageCount, page, hide) ?: return false
        return commitPages(old.layout, PageSide(old.pageStyles, hidden, old.focusModes))
    }

    /** One page-overview edit as an undoable step. Unlike [commitLayout] it allows a hide, which changes no cell. */
    private fun commitPages(layout: HomeLayout, side: PageSide): Boolean {
        if (statePayloadInvalid) return false
        val old = mutable.value
        val before = PageSide(old.pageStyles, old.hiddenPages, old.focusModes)
        if (old.layout == layout && before == side) return false
        undoLayout = old.layout to layout
        redoPair = null
        undoImportSettings = null
        pageSideUndo = Triple(before, side, layout)
        lastMoveOrder = null
        mutable.value = old.copy(homeSlots = layout.slots, widgetPlacements = layout.widgetPlacements,
            minPages = layout.minPages, pageStyles = side.pageStyles, hiddenPages = side.hiddenPages, focusModes = side.focusModes,
            editRevision = old.editRevision + 1, canUndoEdit = true)
        persist()
        return true
    }

    fun setSpotlightSection(section: String, visible: Boolean) = updateSettings(soon = false) {
        it.copy(spotlightHidden = if (visible) it.spotlightHidden - section else it.spotlightHidden + section) }
    fun setSearchEngine(engine: String) = updateSettings(soon = false) { it.copy(searchEngine = engine) }
    fun setSearchCustomUrl(url: String) = updateSettings(soon = true) { it.copy(searchCustomUrl = url.take(500)) }
    fun setIslandEvent(kind: String, enabled: Boolean) = updateSettings(soon = false) {
        it.copy(islandEventsOff = if (enabled) it.islandEventsOff - kind else it.islandEventsOff + kind) }
    fun setLibraryCategories(value: Boolean) = updateSettings(soon = false) { it.copy(libraryCategories = value) }
    fun setLibraryWork(value: Boolean) = updateSettings(soon = false) { it.copy(libraryWork = value) }
    fun setFoldSnapshot(value: Boolean) = updateSettings(soon = false) { it.copy(foldSnapshot = value) }
    fun setStandBy(value: Boolean) = updateSettings(soon = false) { it.copy(standBy = value) }
    fun setStandByCharging(value: Boolean) = updateSettings(soon = false) { it.copy(standByCharging = value) }
    fun setStandByTent(value: Boolean) = updateSettings(soon = false) { it.copy(standByTent = value) }
    fun setStandByStands(value: List<StandAngle>) = updateSettings(soon = false) { it.copy(standByStands = value.take(StandAngles.MAX)) }
    fun setStandBy2(value: Boolean) = updateSettings(soon = false) { it.copy(standBy2 = value) }
    fun setIconStyle(style: IconStyle, tint: Long) = updateSettings(soon = false) { it.copy(iconStyle = style, iconTint = tint) }
    fun setIconShape(shape: IconShape) = updateSettings(soon = false) { it.copy(iconShape = shape) }
    fun setIconPack(pack: String?) = updateSettings(soon = false) { it.copy(iconPack = pack) }
    fun setBadgeStyle(style: BadgeStyle) = updateSettings(soon = false) { it.copy(badgeStyle = style) }
    fun setBadgeColor(color: BadgeColor) = updateSettings(soon = false) { it.copy(badgeColor = color) }
    fun setBadgeLook(look: BadgeLook) = updateSettings(soon = false) { it.copy(badgeLook = look) }
    fun setBadgeSize(size: BadgeSize) = updateSettings(soon = false) { it.copy(badgeSize = size) }
    /** Clear Badges When Opened; turning it off forgets the counts it remembered, so every badge comes back. */
    fun setBadgesWhenOpened(value: Boolean) = updateSettings(soon = false) {
        it.copy(badgesWhenOpened = value, badgesSeen = if (value) it.badgesSeen else emptyMap()) }
    /** An app was opened: the [count] showing on it now is seen, so its badge stays away until a new notification. */
    fun noteBadgeSeen(packageName: String, count: Int) = updateSettings(soon = true) {
        it.copy(badgesSeen = if (count <= 0) it.badgesSeen - packageName else it.badgesSeen + (packageName to count)) }
    /** Keeps the seen counts in step with the notifications showing now (see [BadgesWhenOpened.trimmed]). */
    fun trimBadgesSeen(counts: Map<String, Int>) {
        val seen = mutable.value.badgesSeen
        if (seen.isEmpty()) return
        val trimmed = BadgesWhenOpened.trimmed(counts, seen)
        if (trimmed != seen) updateSettings(soon = true) { it.copy(badgesSeen = trimmed) }
    }
    fun setHomeStrip(value: HomeStrip) = updateSettings(soon = false) { it.copy(homeStrip = value) }
    fun setSwipeDownHome(value: String) = updateSettings(soon = false) { it.copy(swipeDownHome = value) }
    fun setMessagesApp(pkg: String?) = updateSettings(soon = false) { it.copy(messagesApp = pkg) }
    fun setMessagesAvoidDouble(value: Boolean) = updateSettings(soon = false) { it.copy(messagesAvoidDouble = value) }
    fun setIslandAlerts(value: Boolean) = updateSettings(soon = false) { it.copy(islandAlerts = value) }
    fun setIslandAlertApp(packageName: String, enabled: Boolean) = updateSettings(soon = false) {
        it.copy(islandAlertAppsOff = if (enabled) it.islandAlertAppsOff - packageName else it.islandAlertAppsOff + packageName) }
    internal fun setCcLayout(layout: CcSavedLayout?) = updateSettings(soon = false) { it.copy(ccLayout = layout) }
    fun setCcControls(controls: List<String>) = updateSettings(soon = false) { it.copy(ccControls = controls.distinct()) }
    fun setCcSize(size: PanelSize) = updateSettings(soon = false) { it.copy(ccSize = size) }
    fun setCcCentered(value: Boolean) = updateSettings(soon = false) { it.copy(ccCentered = value) }
    internal fun setCcSide(side: CcSide) = updateSettings(soon = false) { it.copy(ccCentered = side == CcSide.MIDDLE, ccLeft = side == CcSide.LEFT) }
    fun setCcLook(look: CcLook) = updateSettings(soon = false) { it.copy(ccLook = look) }
    fun setCcOptions(options: CcOptions) = updateSettings(soon = false) { it.copy(ccOptions = options) }
    /** Reset Control Center, and its Undo: size, look, the middle and the options, in one write. The chosen controls are not touched. */
    internal fun restoreControlCenter(size: PanelSize, centered: Boolean, look: CcLook, options: CcOptions, layout: CcSavedLayout? = null, left: Boolean = false) =
        updateSettings(soon = false) { it.copy(ccSize = size, ccCentered = centered, ccLeft = left, ccLook = look, ccOptions = options, ccLayout = layout) }
    fun setNcLayout(value: NcLayout) = updateSettings(soon = false) { it.copy(ncLayout = value) }
    fun setShadeOverApps(value: Boolean) = updateSettings(soon = false) { it.copy(shadeOverApps = value) }
    fun setShadePull(value: Boolean) = updateSettings(soon = false) { it.copy(shadePull = value) }
    fun setShadePullTab(value: Boolean) = updateSettings(soon = false) { it.copy(shadePullTab = value) }
    fun setPullTarget(value: PullTarget) = updateSettings(soon = false) { it.copy(pullTarget = value) }
    fun setFolderColor(folderId: String, color: Long?) = updateSettings(soon = false) {
        it.copy(folderColors = if (color == null) it.folderColors - folderId else it.folderColors + (folderId to color)) }
    fun setFolderSize(folderId: String, size: FolderSize?) = updateSettings(soon = false) {
        it.copy(folderSizes = if (size == null) it.folderSizes - folderId else it.folderSizes + (folderId to size)) }
    // soon = true: the weight slider's onValueChange fires on every pixel of drag, each one a call here - soon
    // coalesces those into one write after they stop (persistSoon's own purpose), instead of a synchronous
    // persist() blocking the UI thread on every tick, which is what made the slider look stuck.
    fun setBigClockStyle(slot: Int, style: BigClockStyle?) = updateSettings(soon = true) {
        it.copy(bigClockStyles = if (style == null) it.bigClockStyles - slot else it.bigClockStyles + (slot to style)) }
    fun setButtonBar(value: Boolean) = updateSettings(soon = false) { it.copy(buttonBar = value) }
    fun setButtonBarHeight(value: Float) = updateSettings(soon = false) { it.copy(buttonBarHeight = value.coerceIn(44f, 60f)) }
    fun setButtonBarWidth(value: Float) = updateSettings(soon = false) { it.copy(buttonBarWidth = value.coerceIn(.3f, .8f)) }
    fun setButtonBarAndroidOrder(value: Boolean) = updateSettings(soon = false) { it.copy(buttonBarAndroidOrder = value) }
    fun setButtonBarLight(value: Boolean) = updateSettings(soon = false) { it.copy(buttonBarLight = value) }
    fun setButtonBarFade(value: Boolean) = updateSettings(soon = false) { it.copy(buttonBarFade = value) }

    fun setDockEverywhere(value: Boolean) = updateSettings(soon = false) { it.copy(dockEverywhere = value) }
    fun setIslandEverywhere(value: Boolean) = updateSettings(soon = false) { it.copy(islandEverywhere = value) }
    fun setIslandHideFullScreen(value: Boolean) = updateSettings(soon = false) { it.copy(islandHideFullScreen = value) }
    fun setIslandHideLandscape(value: Boolean) = updateSettings(soon = false) { it.copy(islandHideLandscape = value) }
    fun setIslandHideLandscapeInner(value: Boolean) = updateSettings(soon = false) { it.copy(islandHideLandscapeInner = value) }
    fun setHomeRows(value: Int) = updateSettings(soon = false) { it.copy(homeRows = if (value in BASE_APP_ROWS..MAX_APP_ROWS) value else 0) }
    /** Remembers how many app rows fit this screen class's full-screen Home (see [effectiveHomeRows]). */
    fun recordHomeFit(screen: LayoutScreen, rows: Int) {
        val value = rows.coerceIn(BASE_APP_ROWS, MAX_APP_ROWS)
        val old = mutable.value
        if (old.homeFitFor(screen) == value) return
        updateSettings(soon = false) { it.withHomeFit(screen, value) }
    }
    fun setPanelBlur(value: Float) = updateSettings(soon = true) { it.copy(panelBlur = value) }
    fun setNotificationClock(value: Boolean) = updateSettings(soon = false) { it.copy(notificationClock = value) }
    fun setGroupNotifications(value: Boolean) = updateSettings(soon = false) { it.copy(groupNotifications = value) }
    fun setNotificationSections(value: Boolean) = updateSettings(soon = false) { it.copy(notificationSections = value) }
    fun setFoldEffect(value: Boolean) = updateSettings(soon = false) { it.copy(foldEffect = value) }
    fun setFoldIntensity(value: Float) = updateSettings(soon = true) { it.copy(foldIntensity = value) }
    internal fun setDuet(value: com.mccal.folio.duet.DuetOptions) = updateSettings(soon = true) { it.copy(duet = value) }
    /** A package's Duet options and intensity, in one save. */
    internal fun setDuet(value: com.mccal.folio.duet.DuetOptions, intensity: Float) =
        updateSettings(soon = false) { it.copy(duet = value, foldIntensity = intensity.coerceIn(.3f, 1.5f)) }
    fun setStayAwakeOnFold(value: Boolean) = updateSettings(soon = false) { it.copy(stayAwakeOnFold = value) }
    fun setStatusStyle(style: StatusStyle) = updateSettings(soon = true) { it.copy(statusStyle = style) }
    fun setFolioPanels(value: Boolean) = updateSettings(soon = false) { it.copy(folioPanels = value) }
    fun setIsland(value: Boolean) = updateSettings(soon = false) { it.copy(island = value) }
    fun setHidden(id: String, hidden: Boolean) = updateSettings(soon = false) { it.copy(hiddenApps = if (hidden) it.hiddenApps + id else it.hiddenApps - id) }
    /** App Library arrangement ([LibraryOrganizer]): an app's category (null or [builtIn] puts Folio's own back), a category's name, hidden flag and place, the sort, and Reset. */
    internal fun setLibraryCategory(packageName: String, category: LibraryCategory?, builtIn: LibraryCategory?) =
        updateLibrary { LibraryOrganizer.withCategory(it, packageName, category, builtIn) }
    internal fun renameLibraryCategory(category: LibraryCategory, name: String?) = updateLibrary { LibraryOrganizer.withName(it, category, name) }
    internal fun setLibraryCategoryHidden(category: LibraryCategory, hidden: Boolean) = updateLibrary { LibraryOrganizer.withHidden(it, category, hidden) }
    internal fun setLibraryCategoryOrder(ordered: List<LibraryCategory>) = updateLibrary { LibraryOrganizer.withOrder(it, ordered) }
    internal fun setLibrarySort(sort: LibrarySort) = updateLibrary { it.copy(sort = sort) }
    internal fun resetLibraryOrganization() = updateLibrary { LibraryOrganizer.reset(it) }
    internal fun moveLibraryCategory(category: LibraryCategory, by: Int) = updateLibrary { LibraryOrganizer.moved(it, category, by) }
    internal fun setLibraryHiddenTile(on: Boolean) = updateLibrary { it.copy(hiddenTile = on) }
    private fun updateLibrary(change: (LibraryOrganization) -> LibraryOrganization) =
        updateSettings(soon = false) { it.copy(libraryOrganization = change(it.libraryOrganization)) }
    /** Renames one app everywhere it appears; a blank name puts the name Android reports back. */
    fun setAppIconStyle(id: String, override: AppIconOverride) {
        // A picture that is no longer chosen (Reset Icon, Remove Picture) is deleted, so nothing stale is kept.
        if (!override.hasPicture && mutable.value.appIconStyles[id]?.hasPicture == true) AppIconPictures.delete(getApplication(), id)
        updateSettings(soon = false) { it.copy(appIconStyles = editAppIcon(it.appIconStyles, id, override)) }
    }
    fun setIconActions(id: String, actions: IconActions) = updateSettings(soon = false) { it.copy(iconActions = editIconActions(it.iconActions, id, actions)) }
    /** Every icon's actions at once: Reset All, and its Undo. An icon with no gesture left has no entry. */
    fun setAllIconActions(actions: Map<String, IconActions>) = updateSettings(soon = false) { it.copy(iconActions = actions.filterValues { a -> !a.isEmpty }) }
    fun renameApp(id: String, name: String) = updateSettings(soon = false) { s ->
        val names = editAppName(s.appNames, id, name)
        s.copy(appNames = names, apps = s.apps.withAppNames(names))
    }
    fun setLeftHanded(value: Boolean) = updateSettings(soon = false) { it.copy(leftHanded = value) }
    fun setVerticalStatus(value: Boolean) { if (statePayloadInvalid) return; undoLayout = null; undoImportSettings = null; mutable.update { it.copy(verticalStatus = value, canUndoEdit = false) }; persist() }
    fun setGoogleSearch(value: Boolean) { if (statePayloadInvalid) return; undoLayout = null; undoImportSettings = null; mutable.update { it.copy(googleSearch = value, canUndoEdit = false) }; persist() }
    fun setPreset(expanded: Boolean, value: LayoutPreset) = setPreset(if (expanded) LayoutScreen.INNER else LayoutScreen.COVER, value)

    fun setPreset(screen: LayoutScreen, value: LayoutPreset) {
        if (statePayloadInvalid) return
        undoLayout = null; undoImportSettings = null
        mutable.update {
            when (screen) {
                LayoutScreen.COVER -> it.copy(compact = value.sanitized(), canUndoEdit = false)
                LayoutScreen.INNER -> it.copy(expanded = value.sanitized(), canUndoEdit = false)
                // Only a layout that exists can be edited; asking for the upright one without it changes the inner one.
                LayoutScreen.INNER_UPRIGHT -> if (it.portrait != null) it.copy(portrait = value.sanitized(), canUndoEdit = false)
                    else it.copy(expanded = value.sanitized(), canUndoEdit = false)
            }
        }
        // Home updates on every slider step; the write waits until the slider rests.
        persistSoon()
    }

    /** The upright inner screen gets a layout of its own, starting as a copy of the inner one, or goes back to sharing it. */
    /** Full-Width Home for [screen] on or off, as one change that remembers and restores what it replaced. */
    fun setFullWidthHome(screen: LayoutScreen, on: Boolean) {
        if (statePayloadInvalid) return
        undoLayout = null; undoImportSettings = null
        mutable.update { it.withFullWidthHome(screen, on).copy(canUndoEdit = false) }
        persist()
    }

    fun setSeparatePortrait(on: Boolean) {
        if (statePayloadInvalid) return
        undoLayout = null; undoImportSettings = null
        mutable.update {
            val next = it.copy(portrait = if (on) (it.portrait ?: it.expanded) else null, canUndoEdit = false)
            if (on) next else next.withoutFullWidthEntry(LayoutScreen.INNER_UPRIGHT)
        }
        persist()
    }
    val retainedWidgetIds: Set<Int> get() {
        val state = mutable.value
        val undoPlacements = if (state.canUndoEdit) undoLayout?.first?.widgetPlacements.orEmpty() else emptyList()
        val placements = state.widgetPlacements + undoPlacements
        val slots = placements.map { it.slot }.toSet()
        val setAside = if (state.canUndoEdit) WidgetStacks.retained(stacksForUndo(), undoPlacements.map { it.slot }.toSet()) else emptySet()
        // Stacked widgets are retained exactly as long as their placement (or its undoable copy) exists.
        return (placements.map { it.id }.filter { it >= 0 } + WidgetStacks.retained(state.widgetStacks, slots) + setAside +
            TodayWidgets.retained(state.todayWidgets)).toSet()
    }
    val canPruneWidgetIds get() = !statePayloadInvalid
    fun setWidget(slot: Int, id: Int) {
        if (statePayloadInvalid) return
        val old = mutable.value
        val existing = old.layout.placement(slot)
        val next = when {
            id == EMPTY_WIDGET -> removePlacement(old.layout, DropTarget.Widget(slot))
            existing != null -> old.layout.copy(widgetPlacements = old.widgetPlacements.map { if (it.slot == slot) it.copy(id = id) else it },
                widgetRestores = old.widgetRestores.filterNot { it.slot == slot })
            else -> placeWidget(old.layout, migrateSchema5Widgets(List(slot) { EMPTY_WIDGET } + id).single())
        }
        mutable.update { it.copy(widgetPlacements = next.widgetPlacements, widgetRestores = next.widgetRestores,
            canUndoEdit = false, editRevision = it.editRevision + 1) }
        undoLayout = null
        undoImportSettings = null
        persist()
    }

    internal fun restoreLayout(layout: HomeLayout) {
        if (statePayloadInvalid) return
        val installed = (mutable.value.apps.map { it.id } + layout.folders.map { it.id }).toSet()
        mutable.update { it.copy(homeSlots = reconcileHomeSlots(layout.slots, installed),
            leadingSlots = layout.slotsForPage(-1).map { id -> id?.takeIf { it in installed || isFolderId(it) } },
            dock = trimmedDock(dockWithoutAll(layout.dock) { it !in installed && !isFolderId(it) }), widgetPlacements = layout.widgetPlacements,
            folders = layout.folders, widgetRestores = layout.widgetRestores, widgetStacks = emptyMap(),
            canUndoEdit = false, editRevision = it.editRevision + 1) }
        undoLayout = null
        undoImportSettings = null
        persist()
    }

    /** Appearance/behaviour settings: no-op while the saved state is unreadable, then saved. */
    private inline fun updateSettings(soon: Boolean, change: (LauncherState) -> LauncherState) {
        if (statePayloadInvalid) return
        mutable.update(change)
        if (soon) persistSoon() else persist()
    }

    private var persistJob: kotlinx.coroutines.Job? = null
    private var persistPending = false
    /** Coalesces rapid changes (sliders) into one write shortly after they stop. */
    private fun persistSoon() {
        persistJob?.cancel()
        persistPending = true
        persistJob = viewModelScope.launch { kotlinx.coroutines.delay(300); persist() }
    }

    /** Writes a change that is still waiting out its delay, so leaving Home within that moment doesn't lose it. */
    fun flushPending() {
        if (persistPending) {
            persistJob?.cancel()
            persist()
        }
        // Also covers a save still waiting on the background thread: Home may be killed right after this returns.
        saver.flush()
    }

    /** Whether the saved Home layout couldn't be read (it's kept untouched and editing is paused until the user decides). */
    val layoutDamaged get() = statePayloadInvalid

    /**
     * Whether the layout that couldn't be read was saved by a newer Folio (a downgrade). It isn't broken: updating Folio
     * reads it again, so Home offers no Start Fresh for it.
     */
    val layoutFromNewerFolio get() = statePayloadInvalid && sourceSchema > STATE_SCHEMA

    /** Starts over with a default Home after a damaged save; the damaged copy stays as `state_damaged_backup`. */
    fun resetDamagedLayout() {
        if (!statePayloadInvalid) return
        leaveDamagedLayout(restoring = false)
        mutable.update { it.copy(error = null) }
        persist()
        refresh()
    }

    /**
     * Keeps the damaged save as `state_damaged_backup` and lets Home save again. A restored layout replaces what was
     * loaded, so there is nothing left to migrate either, and a refresh that follows must not migrate it.
     */
    private fun leaveDamagedLayout(restoring: Boolean) {
        // Once, like the schema backups beside it: a second damaged layout must not write over the first one,
        // which may be the only copy of a Home someone spent an evening arranging.
        if (!prefs.contains("state_damaged_backup")) {
            prefs.getString("state", null)?.let { prefs.edit().putString("state_damaged_backup", it).apply() }
        }
        statePayloadInvalid = false
        if (restoring) needsMigration = false
    }

    /**
     * What a Layout Backup saves, or null while the layout is damaged: Home then shows a basic stand-in, and a backup
     * of it would be an empty Home.
     */
    fun stateForBackup(): LauncherState? = mutable.value.takeUnless { statePayloadInvalid }

    private fun persist() {
        persistPending = false
        if (readOnly || needsMigration || statePayloadInvalid) return
        // The state is immutable, so the current value is a safe snapshot. Encoding and the disk write happen off the
        // main thread (see LatestWinsSaver), so a drop or resize no longer waits for them.
        saver.submit(mutable.value)
        savedThisRun = true
    }

    /** Whether this run has handed a state to [saver]; see the dock check in refresh. */
    @Volatile private var savedThisRun = false

    /** What the background save needs, worked out from one snapshot: the JSON plus the few values saved beside it. */
    private class EncodedState(val data: String, val schema: Int, val dockMirror: String?, val systemWallpaper: Boolean)

    private fun encodeState(s: LauncherState) = traced("Folio.encodeState") {
        EncodedState(encodeLauncherState(s).toString(), stateSchemaFor(s), dockMirrorJson(s.dock), s.systemWallpaper)
    }

    private fun writeState(e: EncodedState) = traced("Folio.persist") {
        val editor = prefs.edit()
        if (legacyRaw != null && sourceSchema == 2 && !prefs.contains("state_v2_backup"))
            editor.putString("state_v2_backup", legacyRaw)
        if (legacyRaw != null && sourceSchema < 4 && !prefs.contains("state_v3_backup"))
            editor.putString("state_v3_backup", legacyRaw)
        if (legacyRaw != null && sourceSchema < 5 && !prefs.contains("state_v4_backup"))
            editor.putString("state_v4_backup", legacyRaw)
        if (legacyRaw != null && sourceSchema < 6 && !prefs.contains("state_v5_backup"))
            editor.putString("state_v5_backup", legacyRaw)
        if (legacyRaw != null && sourceSchema < 7 && !prefs.contains("state_v6_backup"))
            editor.putString("state_v6_backup", legacyRaw)
        if (legacyRaw != null && sourceSchema < 8 && !prefs.contains("state_v7_backup"))
            editor.putString("state_v7_backup", legacyRaw)
        if (legacyRaw != null && sourceSchema < 9 && !prefs.contains("state_v8_backup"))
            editor.putString("state_v8_backup", legacyRaw)
        // The first save that writes schema 10 (one with icon actions) keeps the schema 9 file it replaces, like every step before it.
        if (legacyRaw != null && v9BackupNeeded(sourceSchema, e.schema, prefs.contains("state_v9_backup")))
            editor.putString("state_v9_backup", legacyRaw)
        if (legacyRaw != null && v10BackupNeeded(sourceSchema, e.schema, prefs.contains("state_v10_backup")))
            editor.putString("state_v10_backup", legacyRaw)
        if (legacyRaw != null && v11BackupNeeded(sourceSchema, e.schema, prefs.contains("state_v11_backup")))
            editor.putString("state_v11_backup", legacyRaw)
        if (e.dockMirror != null) editor.putString(DOCK_MIRROR_KEY, e.dockMirror) else editor.remove(DOCK_MIRROR_KEY)
        editor.putString("state", e.data).putBoolean("initialized", true)
            // Kept beside the state so a restore or theme import that changes it chooses the right window next time.
            .putBoolean(SettingKeys.SYSTEM_WALLPAPER, e.systemWallpaper).apply()
    }

    private fun load(): LauncherState = traced("Folio.decodeState") { runCatching {
        decodeLauncherState(prefs.getString("state", "{}") ?: "{}", legacyRaw, prefs.getString(DOCK_MIRROR_KEY, null))
    }.getOrElse { failure ->
        statePayloadInvalid = legacyRaw != null
        // Counts and types only: the saved text itself holds app names and must stay out of the trail.
        if (!readOnly) Diagnostics.event("Saved Home layout could not be read (schema $sourceSchema, ${failure.javaClass.simpleName}); showing a stand-in Home") // english-only
        LauncherState(loading = false, error = getApplication<Application>().getString(
            if (statePayloadInvalid && sourceSchema > STATE_SCHEMA) R.string.home_layout_saved_by_newer_folio_short
            else R.string.saved_home_layout_could_not_be_read))
    } }

    override fun onCleared() {
        flushPending()
        launcherApps.unregisterCallback(callback)
        if (FolioSettingsBridge.liveModel?.get() === this) FolioSettingsBridge.liveModel = null
    }
}

/**
 * Render adaptive layers through our rounded-square mask, preserving original app artwork. Drawing it differently
 * needs [SavedIcons.FORMAT] bumped, or starts keep showing icons saved the old way.
 */
private fun launcherIcon(drawable: Drawable): Bitmap {
    if (drawable !is AdaptiveIconDrawable) return drawable.toBitmap(144, 144)
    val bitmap = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.clipPath(Path().apply { addRoundRect(0f, 0f, 144f, 144f, 34f, 34f, Path.Direction.CW) })
    drawable.setBounds(0, 0, 144, 144)
    drawable.background?.draw(canvas)
    drawable.foreground?.draw(canvas)
    return bitmap
}

/**
 * Folio's saved state as the JSON `launcher/state` holds, with nothing written yet. Pure, so a backup can carry the same
 * settings Home saves, and a test can tell when a new key appears that no backup rule has been written for ([SetupBackup]).
 */
internal fun encodeLauncherState(s: LauncherState): JSONObject {
    fun preset(p: LayoutPreset) = JSONObject().put("iconSize", p.iconSize).put("rowGap", p.rowGap)
        .put("dockWidth", p.dockWidth).put("dockPosition", p.dockPosition).put("dockAlignToGrid", p.dockAlignToGrid)
        .put("dockPlacement", p.dockPlacement.name).put("statusAlignToGrid", p.statusAlignToGrid).put("statusPosition", p.statusPosition)
        .put("columnGap", p.columnGap).put("dockSpacing", p.dockSpacing).put("widgetScale", p.widgetScale).put("pageTop", p.pageTop).put("dockSize", p.dockSize).put("dockCentered", p.dockCentered).put("dockCompact", p.dockCompact)
    val widgets = JSONArray().also { array -> s.widgetPlacements.forEach { w -> array.put(JSONObject()
        .put("slot", w.slot).put("id", w.id).put("page", w.page).put("column", w.column).put("row", w.row)
        .put("spanX", w.spanX).put("spanY", w.spanY)
        .apply { if (w.offsetX != 0f) put("offsetX", w.offsetX.toDouble()); if (w.offsetY != 0f) put("offsetY", w.offsetY.toDouble()) }) } }
    val folders = JSONArray().also { array -> s.folders.forEach { folder -> array.put(JSONObject()
        .put("id", folder.id).put("title", folder.title).put("apps", JSONArray(folder.appIds))) } }
    val restores = JSONArray().also { array -> s.widgetRestores.forEach { restore -> array.put(JSONObject()
        .put("slot", restore.slot).put("provider", restore.providerComponent).put("userSerial", restore.userSerial)
        .put("title", restore.title).put("profileLabel", restore.profileLabel).put("work", restore.isWork)
        .put("sourceScope", restore.sourceScope)) } }
    return JSONObject().put("schema", stateSchemaFor(s)).put("pinned", JSONArray(s.order)).put("homeSlots", JSONArray(s.homeSlots))
        .put("leadingSlots", JSONArray(s.leadingSlots)).put("dock", JSONArray(s.dock.take(STANDARD_DOCK_SLOTS)))
        .put("widgets", widgets).put("labels", s.labels)
        .put("folders", folders)
        .put("restores", restores)
        .put("googleSearch", s.googleSearch)
        .put("verticalStatus", s.verticalStatus)
        .also { o -> if (s.fullWidthRestore.isNotEmpty()) o.put("fullWidthRestore", JSONObject(s.fullWidthRestore)) }
        .put(SettingKeys.LEFT_HANDED, s.leftHanded)
        .put("hiddenApps", JSONArray(s.hiddenApps.toList()))
        .put("island", s.island)
        .put("folioPanels", s.folioPanels)
        .put("minPages", s.minPages)
        // Only when a page is hidden, so a save from before the Page overview keeps its shape (and an older Folio simply shows every page).
        .also { o -> if (s.hiddenPages.isNotEmpty()) o.put("hiddenPages", JSONArray(s.hiddenPages.sorted())) }
        .put("statusStyle", s.statusStyle.toJson())
        .put("foldEffect", s.foldEffect).put("foldSnapshot", s.foldSnapshot).put("foldIntensity", s.foldIntensity.toDouble()).put("duet", s.duet.toJson()).put("stayAwakeOnFold", s.stayAwakeOnFold)
        .put("panelBlur", s.panelBlur.toDouble()).put("notificationClock", s.notificationClock).put("groupNotifications", s.groupNotifications).put("notificationSections", s.notificationSections)
        .put("searchCustomUrl", s.searchCustomUrl).put("standBy", s.standBy).put("standByCharging", s.standByCharging).put("standByTent", s.standByTent).put("standBy2", s.standBy2).put("standByStands", StandAngles.toJson(s.standByStands)).put("spotlightHidden", JSONArray(s.spotlightHidden.toList())).put("searchEngine", s.searchEngine)
        .put(SettingKeys.ISLAND_EVENTS_OFF, JSONArray(s.islandEventsOff.toList())).put("libraryCategories", s.libraryCategories).put("libraryWork", s.libraryWork).put("iconStyle", s.iconStyle.name).put("iconTint", s.iconTint)
        .put("iconShape", s.iconShape.name).put("iconPack", s.iconPack ?: JSONObject.NULL).put("badgeStyle", s.badgeStyle.name).put("badgeColor", s.badgeColor.name).put("badgeLook", s.badgeLook.name).put("badgeSize", s.badgeSize.name).put("badgesWhenOpened", s.badgesWhenOpened)
        .put("badgesSeen", JSONObject().apply { s.badgesSeen.forEach { (pkg, count) -> put(pkg, count) } }).put("searchPill", s.searchPill).put("homeStrip", s.homeStrip.key).put("swipeDownHome", s.swipeDownHome).put("messagesApp", s.messagesApp ?: JSONObject.NULL).put(SettingKeys.MESSAGES_AVOID_DOUBLE, s.messagesAvoidDouble)
        .put(SettingKeys.ISLAND_ALERTS, s.islandAlerts).put(SettingKeys.ISLAND_ALERT_APPS_OFF, JSONArray(s.islandAlertAppsOff.toList())).put("ccControls", JSONArray(s.ccControls)).also { j -> s.ccLayout?.let { j.put("ccLayout", ccLayoutToJson(it)) } }
        .put("ccSize", s.ccSize.name).put("ccCentered", s.ccCentered).put("ccLeft", s.ccLeft).put("ccLook", s.ccLook.name).also { s.ccOptions.writeTo(it) }.put("ncLayout", s.ncLayout.name)
        // The old switch is kept, so a backup restored in an earlier Folio still opens the same way.
        .put("ncSplit", s.ncLayout == NcLayout.FULL_SCREEN).put("shadeOverApps", s.shadeOverApps).put("shadePull", s.shadePull).put("shadePullTab", s.shadePullTab).put("pullTarget", s.pullTarget.name)
        .put("widgetStacks", JSONObject().apply { s.widgetStacks.forEach { (slot, ids) -> put(slot.toString(), JSONArray(ids)) } })
        .put("stackRotate", s.stackRotate).put("railActivitiesUnderStatus", s.railActivities).put("addNewAppsToHome", s.addNewAppsToHome)
        .put("layoutHistory", s.layoutHistory).put("dockRecentDots", s.dockRecentDots)
        .put("installedTweaks", JSONArray(s.installedTweaks.toList()))
        .put("folderColumns", s.folderColumns).put("folderBackground", s.folderBackground.name)
        .put("labelSize", s.labelSize.name).put("motionSpeed", s.motionSpeed.name).put("holdDelay", s.holdDelay.name).put("pageEffect", s.pageEffect.name)
        .put("lastPageEffect", s.lastPageEffect.name)
        .put("packagedEffects", JSONArray().apply { s.packagedEffects.forEach { put(it.toJson()) } })
        .put("packagedEffectId", s.packagedEffectId ?: JSONObject.NULL)
        .put("oscillationOk", JSONObject(s.oscillationOk))
        .put("widgetGlass", s.widgetGlass.toDouble()).put("glassOutline", s.glassOutline.toDouble())
        .put("focusModes", focusModesToJson(s.focusModes))
        .put("activeFocus", s.activeFocus ?: "").put("leftPage", s.leftPage).put("todayUnfolded", s.todayUnfolded).put("unfoldedSeamlessGap", s.unfoldedSeamlessGap).put("todaySuggestions", s.todaySuggestions).put("systemWallpaper", s.systemWallpaper).put("homeInk", s.homeInk).put("tintedGlass", s.tintedGlass).put("glassTint", s.glassTint.toDouble()).put("reduceTransparency", s.reduceTransparency).put("strongerLabels", s.strongerLabels).put("followBatterySaver", s.followBatterySaver)
        .put("roundedCorners", s.roundedCorners).put("cornerRadius", s.cornerRadius.toDouble())
        .put("dimWallpaperDark", s.dimWallpaperDark).put("homeScrim", s.homeScrim).put("liquidGlass", s.liquidGlass.toJson()).put("iconTintFromWallpaper", s.iconTintFromWallpaper)
        .put("tintNotifications", s.tintNotifications).put("tintMedia", s.tintMedia).put("dockMagnify", s.dockMagnify).put("appPanels", s.appPanels).put("haptics", s.haptics).put(SettingKeys.HAPTIC_OFF, if (s.hapticOff.isEmpty()) null else hapticOffToJson(s.hapticOff)).put("lockCover", s.lockCover)
        .put("featureScopes", JSONObject().apply { s.featureScopes.forEach { (id, m) -> put(id, JSONObject(m as Map<*, *>)) } })
        .put("tweakOptions", JSONObject().apply { s.tweakOptions.forEach { (id, m) -> put(id, JSONObject(m as Map<*, *>)) } }).put("notificationAppRow", s.notificationAppRow)
        .put("pageScrub", s.pageScrub).put("reduceMotion", s.reduceMotion).put("wallpaperMotion", s.wallpaperMotion).put("liveIcons", s.liveIcons).put("liveIconLook", s.liveIconLook)
        .put("triggerActions", JSONObject().apply { s.triggerActions.forEach { (k, v) -> put(k, v) } })
        .put("todayWidgets", JSONArray().apply { s.todayWidgets.forEach { put(JSONObject().put("id", it.id).put("size", it.size.name)) } })
        .put("folderColors", JSONObject().apply { s.folderColors.forEach { (id, c) -> put(id, c) } })
        .put("folderSizes", JSONObject().apply { s.folderSizes.forEach { (id, sz) -> put(id, JSONObject().put("w", sz.width.toDouble()).put("h", sz.height.toDouble())) } })
        .put("bigClockStyles", JSONObject().apply { s.bigClockStyles.forEach { (slot, st) ->
            put(slot.toString(), JSONObject().put("mode", st.mode).put("customIndex", st.customIndex).put("weight", st.weight)
                .put("size", st.size.toDouble()).put("face", st.face).put("shadow", st.shadow).put("date", st.date)
                .put("showNext", st.showNext).put("align", st.align)
                .put("stacked", st.stacked).put("hours", st.hours).put("ampm", st.ampm).put("color", st.color)) } })
        .put("iconStacks", JSONObject().apply { s.iconStacks.forEach { (id, apps) -> put(id, JSONArray(apps)) } })
        .put("appNames", JSONObject().apply { s.appNames.forEach { (id, name) -> put(id, name) } })
        .put("appIconStyles", appIconStylesToJson(s.appIconStyles))
        // Only when there are some, so a save from before this existed keeps its shape.
        .also { o -> if (s.iconActions.isNotEmpty()) o.put("iconActions", iconActionsToJson(s.iconActions)) }
        .also { o -> if (!s.libraryOrganization.isDefault) o.put(LIBRARY_ORGANIZATION_KEY, LibraryOrganizer.toJson(s.libraryOrganization)) }
        .put("pageStyles", JSONObject().apply { s.pageStyles.forEach { (page, style) -> put(page.toString(), JSONObject().put("scale", style.iconScale.toDouble())
            .apply { style.labels?.let { put("labels", it) } }) } })
        .put(SettingKeys.DOCK_EVERYWHERE, s.dockEverywhere).put(SettingKeys.ISLAND_EVERYWHERE, s.islandEverywhere)
        .put(SettingKeys.ISLAND_HIDE_FULL_SCREEN, s.islandHideFullScreen).put(SettingKeys.ISLAND_HIDE_LANDSCAPE, s.islandHideLandscape)
        .also { o -> if (s.islandHideLandscapeInner) o.put(SettingKeys.ISLAND_HIDE_LANDSCAPE_INNER, true) }
        .put(SettingKeys.BUTTON_BAR, s.buttonBar).put(SettingKeys.BUTTON_BAR_HEIGHT, s.buttonBarHeight.toDouble())
        .put(SettingKeys.BUTTON_BAR_WIDTH, s.buttonBarWidth.toDouble()).put(SettingKeys.BUTTON_BAR_ANDROID_ORDER, s.buttonBarAndroidOrder)
        .put(SettingKeys.BUTTON_BAR_LIGHT, s.buttonBarLight).put(SettingKeys.BUTTON_BAR_FADE, s.buttonBarFade)
        .put("compact", preset(s.compact)).put("expanded", preset(s.expanded))
        .also { o -> s.portrait?.let { o.put("portrait", preset(it)) } }
        .put("homeRows", s.homeRows).put("homeFitCompact", s.homeFitCompact).put("homeFitExpanded", s.homeFitExpanded).put("homeFitUpright", s.homeFitUpright)
        .also { o -> s.simple?.let { o.put("simple", it.toJson()) } }
}

/**
 * Reads Folio's saved state (any schema it knows), upgrading older layouts. Throws when the saved text is damaged, so
 * the caller can keep it untouched and tell the user. [legacyRaw] is the pre-schema-2 payload, when there was one.
 */
internal fun decodeLauncherState(raw: String, legacyRaw: String?, dockMirror: String? = null): LauncherState {
    val j = JSONObject(raw)
    fun preset(key: String, default: LayoutPreset): LayoutPreset {
        val p = j.optJSONObject(key) ?: return default
        val loaded = LayoutPreset(p.optDouble("iconSize", default.iconSize.toDouble()).toFloat(),
            p.optDouble("rowGap", default.rowGap.toDouble()).toFloat(),
            p.optDouble("dockWidth", default.dockWidth.toDouble()).toFloat(),
            p.optDouble("dockPosition", default.dockPosition.toDouble()).toFloat(),
            p.optBoolean("dockAlignToGrid", true), DockPlacement.parse(p.optString("dockPlacement")),
            // 0.6.5 development builds saved "statusTop" (the top of the screen).
            p.optBoolean("statusAlignToGrid", !p.optBoolean("statusTop", false)),
            p.optDouble("statusPosition", 0.0).toFloat(),
            p.optDouble("columnGap", DEFAULT_COLUMN_GAP.toDouble()).toFloat(), p.optDouble("dockSpacing", 0.0).toFloat(),
            p.optDouble("widgetScale", 1.0).toFloat(), p.optBoolean("pageTop", false),
            p.optDouble("dockSize", 1.0).toFloat(), p.optBoolean("dockCentered", false), p.optBoolean("dockCompact", false)).sanitized()
        return upgradePreset(loaded, j.optInt("schema", 1), key == "expanded")
    }
    val order = j.optJSONArray(if (j.optInt("schema", 1) >= 2) "pinned" else "order") ?: JSONArray()
    val cells = j.optJSONArray("homeSlots").takeIf { j.optInt("schema", 1) >= 4 } ?: order
    val schema = j.optInt("schema", 1)
    require(schema <= STATE_SCHEMA) { "Unsupported saved-state schema $schema" }
    // Schemas 6–8 saved 24-cell pages; the same cells keep their place on 36-cell pages (More rows).
    val legacyGrid = schema in 6..8
    val rawSlots = List(cells.length()) { cells.optString(it).takeIf { id -> id.isNotBlank() && id != "null" } }
        .let { if (legacyGrid) migrateLegacyHomeSlots(it) else it }
    val legacySlots = normalizeHomeSlots(rawSlots)
    val rawLeadingSlots = if (schema >= 8) {
        val leading = j.optJSONArray("leadingSlots") ?: error("Schema 8 requires a leading slot array")
        val size = if (legacyGrid) LEGACY_HOME_CELLS else HOME_CELLS
        require(leading.length() == size)
        migrateLegacyLeadingSlots(List(size) { leading.optString(it).takeIf { id -> id.isNotBlank() && id != "null" } })
    } else List(HOME_CELLS) { null }
    val dockArray = j.optJSONArray("dock")
    // Four slots, or as many as were saved up to the most the dock holds; a damaged length can never be fewer than four.
    val savedDock = List((dockArray?.length() ?: MIN_DOCK_SLOTS).coerceIn(MIN_DOCK_SLOTS, MAX_DOCK_SLOTS)) { dockArray?.optString(it)?.takeIf { it.isNotBlank() && it != "null" } }
    val loadedDock = trimmedDock(mergeDockMirror(savedDock, dockMirror, (legacySlots + rawLeadingSlots).filterNotNull().toSet()))
    val widgetArray = j.optJSONArray("widgets")
    val placements = if (schema >= 6) {
        require(widgetArray != null) { "Schema $schema requires a widget placement array" }
        fun strictInt(objectValue: JSONObject, key: String): Int {
            val number = objectValue.get(key) as? Number ?: error("$key must be an integer")
            val value = number.toDouble()
            require(value.isFinite() && value % 1.0 == 0.0 && value >= Int.MIN_VALUE && value <= Int.MAX_VALUE) {
                "$key must be a finite integer"
            }
            return value.toInt()
        }
        List(widgetArray.length()) { index ->
            val w = widgetArray.getJSONObject(index)
            WidgetPlacement(strictInt(w, "slot"), strictInt(w, "id"), strictInt(w, "page"), strictInt(w, "column"), strictInt(w, "row"),
                strictInt(w, "spanX"), strictInt(w, "spanY"),
                w.optDouble("offsetX", 0.0).toFloat().takeIf { it.isFinite() }?.coerceIn(-MAX_WIDGET_OFFSET, MAX_WIDGET_OFFSET) ?: 0f,
                w.optDouble("offsetY", 0.0).toFloat().takeIf { it.isFinite() }?.coerceIn(-MAX_WIDGET_OFFSET, MAX_WIDGET_OFFSET) ?: 0f).let { if (legacyGrid) migrateLegacyWidgetPlacement(it) else it }
        }.also { loaded ->
            require(loaded.map { it.slot }.distinct().size == loaded.size) { "Widget placement slots must be unique" }
            loaded.forEach { placement ->
                val baseGeometry = placement.slot >= 0 && placement.id != EMPTY_WIDGET && placement.page >= -1 &&
                    placement.column >= 0 && placement.row >= 0 && placement.spanX in 1..GRID_COLUMNS &&
                    placement.spanY in 1..GRID_ROWS && placement.column + placement.spanX <= GRID_COLUMNS
                val insideGrid = placement.row + placement.spanY <= GRID_ROWS
                val migratedOverflow = placement.page > 0 && placement.slot / 3 == placement.page && placement.slot % 3 == 2 &&
                    placement.column == 0 && placement.row == GRID_ROWS && placement.spanX == GRID_COLUMNS && placement.spanY == 4
                require(baseGeometry && (insideGrid || migratedOverflow)) { "Invalid widget placement" }
            }
        }
    } else {
        val ids = if (schema < 5) List(3) { index ->
            (widgetArray?.optInt(index, -1) ?: -1).let {
                if (it < 0) listOf(CLOCK_WIDGET, DATE_WIDGET, INFO_WIDGET)[index] else it
            }
        } else List(widgetArray?.length() ?: 0) { widgetArray!!.optInt(it, EMPTY_WIDGET) }
        migrateSchema5Widgets(ids)
    }.filterNot { placement -> schema < 8 && placement == WidgetPlacement(2, INFO_WIDGET, -1, 0, 0, 4, 6) }
    val folders = if (schema >= 7) {
        val array = j.optJSONArray("folders") ?: error("Schema 7 requires a folder array")
        List(array.length()) { index ->
            val item = array.getJSONObject(index)
            val apps = item.getJSONArray("apps")
            FolderEntry(item.getString("id"), item.getString("title"), List(apps.length()) { apps.getString(it) })
        }.also { loaded ->
            require(loaded.map(FolderEntry::id).distinct().size == loaded.size)
            require(loaded.flatMap(FolderEntry::appIds).distinct().size == loaded.sumOf { it.appIds.size })
            loaded.forEach { folder ->
                require(isFolderId(folder.id) && folder.title.isNotBlank() && folder.appIds.size >= 2)
                require(folder.appIds.none { it.isBlank() || isReservedFolderId(it) })
            }
            val children = loaded.flatMapTo(mutableSetOf(), FolderEntry::appIds)
            val folderIds = loaded.mapTo(mutableSetOf(), FolderEntry::id)
            val rawFolderRefs = (rawSlots + rawLeadingSlots).filterNotNull().filter(::isReservedFolderId)
            require(rawFolderRefs.all(::isFolderId))
            require(rawFolderRefs.size == folderIds.size && rawFolderRefs.toSet() == folderIds)
            require((rawSlots + rawLeadingSlots).none { it in children } &&
                loadedDock.none { it in children || (it != null && isReservedFolderId(it)) })
        }
    } else emptyList()
    if (schema >= 8) {
        val leadingIds = rawLeadingSlots.filterNotNull()
        require(leadingIds.distinct().size == leadingIds.size) {
            "An unfolded-only shortcut appears more than once"
        }
        val leadingApps = leadingIds.filterNot(::isReservedFolderId)
        val otherApps = rawSlots.filterNotNull().filterNot(::isReservedFolderId) +
            loadedDock.filterNotNull() + folders.flatMap(FolderEntry::appIds)
        require(leadingApps.none { it in otherApps }) {
            "An unfolded-only app shortcut appears on another surface"
        }
        val occupiedLeadingCells = rawLeadingSlots.indices
            .filterTo(mutableSetOf()) { rawLeadingSlots[it] != null }
            .mapTo(mutableSetOf()) { homeCellIndex(-1, it) }
        require(placements.filter { it.page == -1 }.none { placement ->
            placement.coveredIndices().any { it in occupiedLeadingCells }
        }) { "An unfolded-only shortcut overlaps a widget" }
    }
    val restores = if (schema >= 7) {
        val array = j.optJSONArray("restores") ?: JSONArray()
        List(array.length()) { index ->
            val item = array.getJSONObject(index)
            WidgetRestore(item.getInt("slot"), item.getString("provider"), item.getLong("userSerial"),
                item.getString("title"), item.getString("profileLabel"), item.optBoolean("work", false),
                item.optString("sourceScope").takeIf { it.isNotBlank() && it != "null" })
        }.also { loaded ->
            require(loaded.map(WidgetRestore::slot).distinct().size == loaded.size)
            loaded.forEach { restore ->
                require(restore.slot >= 0 && restore.userSerial >= 0 && restore.title.isNotBlank() &&
                    restore.profileLabel.isNotBlank() && ComponentName.unflattenFromString(restore.providerComponent) != null)
            }
            require(placements.filter { it.id == NEEDS_BINDING_WIDGET }.map { it.slot }.toSet() == loaded.map { it.slot }.toSet())
        }
    } else emptyList()
    return LauncherState(homeSlots = if (schema in 2..5) migrateSchema5Apps(legacySlots) else legacySlots,
        leadingSlots = rawLeadingSlots,
        dock = loadedDock,
        widgetPlacements = placements, folders = folders, widgetRestores = restores,
        googleSearch = j.optBoolean("googleSearch", true),
        labels = j.optBoolean("labels", true), compact = preset("compact", defaultPreset(LayoutScreen.COVER)),
        expanded = preset("expanded", LayoutPreset()), fullWidthRestore = j.optJSONObject("fullWidthRestore")?.let { o -> o.keys().asSequence().associateWith { o.optString(it) }.filterValues(String::isNotBlank) }.orEmpty(),
        portrait = j.optJSONObject("portrait")?.let { preset("portrait", LayoutPreset()) }, verticalStatus = j.optBoolean("verticalStatus", true),
        leftHanded = j.optBoolean("leftHanded", false),
        hiddenApps = j.optJSONArray("hiddenApps")?.let { a -> (0 until a.length()).map(a::getString).toSet() } ?: emptySet(),
        island = j.optBoolean("island", true),
        folioPanels = j.optBoolean("folioPanels", true),
        minPages = j.optInt("minPages", 1).coerceIn(1, 20),
        hiddenPages = j.optJSONArray("hiddenPages")?.let { a -> (0 until a.length()).map { a.optInt(it, -1) }.filter { it >= 0 }.toSet() } ?: emptySet(),
        statusStyle = StatusStyle.fromJson(j.optJSONObject("statusStyle")),
        foldEffect = j.optBoolean("foldEffect", true), foldSnapshot = j.optBoolean("foldSnapshot", false), foldIntensity = j.optDouble("foldIntensity", 1.0).toFloat().coerceIn(.3f, 1.5f), // A save from before Duet had today's fold, which is the Duo style; only a new save carries a choice.
        duet = if (j.has("duet") || j.length() == 0) com.mccal.folio.duet.DuetOptions.fromJson(j.optJSONObject("duet")) else com.mccal.folio.duet.DuetOptions(style = com.mccal.folio.duet.DuetStyles.DUO.id),
        stayAwakeOnFold = j.optBoolean("stayAwakeOnFold", true),
        panelBlur = j.optDouble("panelBlur", 1.0).toFloat().coerceIn(0f, 1f), notificationClock = j.optBoolean("notificationClock", true),
        groupNotifications = j.optBoolean("groupNotifications", true),
        notificationSections = j.optBoolean("notificationSections", false),
        standBy = j.optBoolean("standBy", true),
        standByCharging = j.optBoolean("standByCharging", true),
        standByTent = j.optBoolean("standByTent", false),
        standBy2 = j.optBoolean("standBy2", false),
        standByStands = StandAngles.fromJson(j.optJSONArray("standByStands")),
        spotlightHidden = j.optJSONArray("spotlightHidden")?.let { a -> (0 until a.length()).map(a::getString).toSet() } ?: emptySet(),
        searchEngine = j.optString("searchEngine", "GOOGLE").takeIf { it == CUSTOM_SEARCH || runCatching { WebSearchTarget.valueOf(it) }.isSuccess } ?: "GOOGLE",
        searchCustomUrl = j.optString("searchCustomUrl", "").take(500),
        islandEventsOff = j.optJSONArray(SettingKeys.ISLAND_EVENTS_OFF)?.let { a -> (0 until a.length()).map(a::getString).toSet() } ?: emptySet(),
        libraryCategories = j.optBoolean("libraryCategories", true),
        libraryWork = j.optBoolean("libraryWork", true),
        iconStyle = runCatching { IconStyle.valueOf(j.optString("iconStyle")) }.getOrDefault(IconStyle.DEFAULT),
        iconTint = j.optLong("iconTint", FolioColors.Value.Warning),
        iconShape = runCatching { IconShape.valueOf(j.optString("iconShape")) }.getOrDefault(IconShape.DEFAULT),
        iconPack = j.optString("iconPack").takeIf { it.isNotBlank() && it != "null" },
        badgeStyle = runCatching { BadgeStyle.valueOf(j.optString("badgeStyle")) }.getOrDefault(BadgeStyle.DOT),
        badgeColor = runCatching { BadgeColor.valueOf(j.optString("badgeColor")) }.getOrDefault(BadgeColor.RED),
        badgeLook = runCatching { BadgeLook.valueOf(j.optString("badgeLook")) }.getOrDefault(BadgeLook.IOS),
        badgeSize = runCatching { BadgeSize.valueOf(j.optString("badgeSize")) }.getOrDefault(BadgeSize.STANDARD),
        badgesWhenOpened = j.optBoolean("badgesWhenOpened", false),
        badgesSeen = j.optJSONObject("badgesSeen")?.let { o -> o.keys().asSequence().associateWith { o.getInt(it) }.filterValues { it > 0 } } ?: emptyMap(),
        homeStrip = HomeStrip.read(j.optString("homeStrip").takeIf { it.isNotEmpty() }, j.optBoolean("searchPill", true)),
        // Up to 0.6.0 this was a switch for Spotlight alone.
        swipeDownHome = j.optString("swipeDownHome", "").ifBlank { if (j.optBoolean("swipeDownSearch", true)) "SPOTLIGHT" else "OFF" },
        messagesApp = j.optString("messagesApp").takeIf { it.isNotBlank() && it != "null" },
        messagesAvoidDouble = j.optBoolean(SettingKeys.MESSAGES_AVOID_DOUBLE, true),
        islandAlerts = j.optBoolean(SettingKeys.ISLAND_ALERTS, false),
        islandAlertAppsOff = j.optJSONArray(SettingKeys.ISLAND_ALERT_APPS_OFF)?.let { a -> (0 until a.length()).map(a::getString).toSet() } ?: emptySet(),
        ccControls = j.optJSONArray("ccControls")?.let { a -> (0 until a.length()).map(a::getString).filter { name -> CcControl.entries.any { it.name == name } } }
            ?: CcControl.DEFAULTS,
        ccLayout = ccLayoutFromJson(j.optJSONObject("ccLayout")),
        ccSize = runCatching { PanelSize.valueOf(j.optString("ccSize")) }.getOrDefault(PanelSize.STANDARD),
        ccCentered = j.optBoolean("ccCentered", false),
        ccLeft = j.optBoolean("ccLeft", false),
        ccLook = runCatching { CcLook.valueOf(j.optString("ccLook")) }.getOrDefault(CcLook.CLEAR),
        ccOptions = CcOptions.read(j),
        ncLayout = ncLayoutFrom(j.optString("ncLayout").ifEmpty { null }, if (j.has("ncSplit")) j.optBoolean("ncSplit") else null),
        shadeOverApps = j.optBoolean("shadeOverApps", false),
        shadePull = j.optBoolean("shadePull", false),
        shadePullTab = j.optBoolean("shadePullTab", true),
        pullTarget = pullTargetFrom(j.optString("pullTarget").ifEmpty { null }),
        widgetStacks = j.optJSONObject("widgetStacks")?.let { o -> o.keys().asSequence().mapNotNull { key ->
            val ids = o.optJSONArray(key) ?: return@mapNotNull null
            key.toIntOrNull()?.let { slot -> slot to (0 until ids.length()).map(ids::getInt) }
        }.toMap() } ?: emptyMap(),
        stackRotate = j.optBoolean("stackRotate", true),
        railActivities = j.optBoolean("railActivitiesUnderStatus", false),
        addNewAppsToHome = j.optBoolean("addNewAppsToHome", false),
        layoutHistory = j.optBoolean("layoutHistory", false), dockRecentDots = j.optBoolean("dockRecentDots", false),
        folderColumns = j.optInt("folderColumns", 0).takeIf { it in setOf(0, 3, 4) } ?: 0,
        folderBackground = runCatching { FolderBackground.valueOf(j.optString("folderBackground")) }.getOrDefault(FolderBackground.GLASS),
        labelSize = runCatching { LabelSize.valueOf(j.optString("labelSize")) }.getOrDefault(LabelSize.STANDARD),
        motionSpeed = runCatching { MotionSpeed.valueOf(j.optString("motionSpeed")) }.getOrDefault(MotionSpeed.STANDARD),
        holdDelay = runCatching { HoldDelay.valueOf(j.optString("holdDelay")) }.getOrDefault(HoldDelay.STANDARD),
        // A save from before Page Effects, and anything unrecognised, reads as the flat swipe.
        pageEffect = PageEffect.of(j.optString("pageEffect")),
        // Before 0.6.7.2 this wasn't saved: the effect in use, else the cube.
        lastPageEffect = PageEffect.of(j.optString("lastPageEffect", j.optString("pageEffect"))).takeIf { it != PageEffect.NONE } ?: PageEffect.CUBE,
        packagedEffects = j.optJSONArray("packagedEffects")?.let { a -> (0 until a.length()).mapNotNull { PackagedPageEffect.from(a.optJSONObject(it)) } }.orEmpty(),
        packagedEffectId = j.optString("packagedEffectId").takeIf { it.isNotBlank() && it != "null" },
        oscillationOk = j.optJSONObject("oscillationOk")?.let { o -> o.keys().asSequence().associateWith { o.optString(it) }.filterValues(String::isNotBlank) }.orEmpty(),
        widgetGlass = j.optDouble("widgetGlass", .26).toFloat().coerceIn(0f, 1f), glassOutline = j.optDouble("glassOutline", .16).toFloat().coerceIn(0f, 1f),
        focusModes = focusModesFromJson(j.optJSONArray("focusModes")),
        activeFocus = j.optString("activeFocus").takeIf { it.isNotEmpty() },
        leftPage = j.optString("leftPage", "TODAY").takeIf { it in setOf("TODAY", "DISCOVER", "NONE") } ?: "TODAY",
        todaySuggestions = j.optBoolean("todaySuggestions", true),
        todayUnfolded = j.optString("todayUnfolded", "PAGE").takeIf { it in setOf("PAGE", "BESIDE", "OFF") } ?: "PAGE",
        unfoldedSeamlessGap = j.optBoolean("unfoldedSeamlessGap", true),
        systemWallpaper = j.optBoolean("systemWallpaper", false),
        homeInk = j.optString("homeInk", "AUTO").takeIf { it in setOf("AUTO", "LIGHT", "DARK") } ?: "AUTO",
        tintedGlass = j.optBoolean("tintedGlass", true),
        glassTint = j.optDouble("glassTint", .5).toFloat().takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: .5f,
        reduceTransparency = j.optBoolean("reduceTransparency", false),
        strongerLabels = j.optBoolean("strongerLabels", false),
        followBatterySaver = j.optBoolean("followBatterySaver", true),
        roundedCorners = j.optBoolean("roundedCorners", false), cornerRadius = j.optDouble("cornerRadius", 40.0).toFloat().coerceIn(16f, 72f), dimWallpaperDark = j.optBoolean("dimWallpaperDark", true),
        homeScrim = j.optBoolean("homeScrim", true),
        liquidGlass = LiquidGlass.fromJson(j.optJSONObject("liquidGlass")),
        iconTintFromWallpaper = j.optBoolean("iconTintFromWallpaper", false),
        tintNotifications = j.optBoolean("tintNotifications", true), tintMedia = j.optBoolean("tintMedia", true),
        dockMagnify = j.optBoolean("dockMagnify", false), appPanels = j.optBoolean("appPanels", true), haptics = j.optBoolean("haptics", true), hapticOff = hapticOffFromJson(j.optJSONArray(SettingKeys.HAPTIC_OFF)), lockCover = j.optBoolean("lockCover", true),
        featureScopes = j.optJSONObject("featureScopes")?.let { o -> o.keys().asSequence().associateWith { id ->
            o.optJSONObject(id)?.let { inner -> inner.keys().asSequence().associateWith { inner.getString(it) } }.orEmpty()
        } } ?: emptyMap(),
        tweakOptions = TweakOptions.cleaned(j.optJSONObject("tweakOptions")?.let { o -> o.keys().asSequence().associateWith { id ->
            o.optJSONObject(id)?.let { inner -> inner.keys().asSequence().associateWith { inner.optString(it) } }.orEmpty()
        } } ?: emptyMap()),
        notificationAppRow = j.optBoolean("notificationAppRow", true), pageScrub = j.optBoolean("pageScrub", true), reduceMotion = j.optBoolean("reduceMotion", false),
        wallpaperMotion = j.optBoolean("wallpaperMotion", true), liveIcons = j.optBoolean("liveIcons", true),
        liveIconLook = j.optString("liveIconLook", "AUTO").takeIf { it in setOf("AUTO", "LIGHT", "DARK") } ?: "AUTO",
        triggerActions = j.optJSONObject("triggerActions")?.let { o -> o.keys().asSequence().associateWith { o.getString(it) } } ?: emptyMap(),
        todayWidgets = j.optJSONArray("todayWidgets")?.let { a -> (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let { o -> runCatching { TodayWidget(o.getInt("id"), TodaySize.valueOf(o.getString("size"))) }.getOrNull() }
        } } ?: DEFAULT_TODAY_WIDGETS,
        folderColors = j.optJSONObject("folderColors")?.let { o -> o.keys().asSequence().associateWith { o.getLong(it) } } ?: emptyMap(),
        // Defensive against a hand-edited or older-build settings file, the same way pageStyles coerces iconScale.
        folderSizes = j.optJSONObject("folderSizes")?.let { o -> o.keys().asSequence().mapNotNull { id ->
            val sz = o.optJSONObject(id) ?: return@mapNotNull null
            id to FolderSize(sz.optDouble("w", -1.0).toFloat().coerceIn(100f, 2000f), sz.optDouble("h", -1.0).toFloat().coerceIn(100f, 2000f))
        }.toMap() } ?: emptyMap(),
        bigClockStyles = j.optJSONObject("bigClockStyles")?.let { o -> o.keys().asSequence().mapNotNull { key ->
            val slot = key.toIntOrNull() ?: return@mapNotNull null
            val st = o.optJSONObject(key) ?: return@mapNotNull null
            val mode = st.optString("mode", "AUTO").takeIf { it in setOf("AUTO", "WALLPAPER", "WHITE", "CUSTOM", "COLOR") } ?: "AUTO"
            fun pick(key: String, allowed: Set<String>, fallback: String) = st.optString(key, fallback).takeIf { it in allowed } ?: fallback
            slot to BigClockStyle(mode, st.optInt("customIndex", 0).coerceIn(0, 4), st.optInt("weight", 600).coerceIn(100, 900),
                st.optDouble("size", 1.0).toFloat().coerceIn(.7f, 1.3f), pick("face", setOf("SANS", "ROUNDED", "SERIF", "MONO"), "SANS"),
                pick("shadow", setOf("OFF", "SOFT", "GLOW"), "SOFT"), pick("date", setOf("LONG", "SHORT", "OFF"), "LONG"),
                st.optBoolean("showNext", true), pick("align", setOf("LEFT", "CENTER", "RIGHT"), "CENTER"),
                st.optBoolean("stacked", false), pick("hours", setOf("SYSTEM", "12", "24"), "SYSTEM"), st.optBoolean("ampm", false),
                LiquidGlass.opaque(st.optLong("color", FolioColors.Value.White)))
        }.toMap() } ?: emptyMap(),
        pageStyles = j.optJSONObject("pageStyles")?.let { o -> o.keys().asSequence().mapNotNull { key ->
            val page = key.toIntOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null
            val style = o.optJSONObject(key) ?: return@mapNotNull null
            page to PageStyle(style.optDouble("scale", 1.0).toFloat().coerceIn(.7f, 1.3f), if (style.has("labels")) style.optBoolean("labels") else null)
        }.toMap() } ?: emptyMap(),
        // Held to the same shape as a name typed into the rename field: settings written by an older build, or a
        // file someone edited by hand, shouldn't be able to hang a paragraph under an icon.
        appNames = j.optJSONObject("appNames")?.let { o -> o.keys().asSequence()
            .associateWith { o.optString(it).trim().takeAppName() }
            .filterValues(String::isNotBlank) } ?: emptyMap(),
        appIconStyles = appIconStylesFromJson(j.optJSONObject("appIconStyles")),
        iconActions = iconActionsFromJson(j.optJSONObject("iconActions")),
        libraryOrganization = LibraryOrganizer.fromJson(j.optJSONObject(LIBRARY_ORGANIZATION_KEY)),
        iconStacks = j.optJSONObject("iconStacks")?.let { o -> o.keys().asSequence().associateWith { key ->
            o.optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) } }.orEmpty()
        }.filterValues { it.isNotEmpty() } } ?: emptyMap(),
        dockEverywhere = j.optBoolean("dockEverywhere", false), islandEverywhere = j.optBoolean("islandEverywhere", false),
        islandHideFullScreen = j.optBoolean(SettingKeys.ISLAND_HIDE_FULL_SCREEN, true),
        islandHideLandscape = j.optBoolean(SettingKeys.ISLAND_HIDE_LANDSCAPE, false),
        islandHideLandscapeInner = j.optBoolean(SettingKeys.ISLAND_HIDE_LANDSCAPE_INNER, false),
        buttonBar = j.optBoolean(SettingKeys.BUTTON_BAR, false),
        buttonBarHeight = j.optDouble(SettingKeys.BUTTON_BAR_HEIGHT, 52.0).toFloat().coerceIn(44f, 60f),
        buttonBarWidth = j.optDouble(SettingKeys.BUTTON_BAR_WIDTH, .5).toFloat().coerceIn(.3f, .8f),
        buttonBarAndroidOrder = j.optBoolean(SettingKeys.BUTTON_BAR_ANDROID_ORDER, false),
        buttonBarLight = j.optBoolean(SettingKeys.BUTTON_BAR_LIGHT, false),
        buttonBarFade = j.optBoolean(SettingKeys.BUTTON_BAR_FADE, true),
        // Automatic is the new default, but it must not rearrange a Home that already exists: a save written before
        // this release comes back fixed at the four rows it was drawn with, and Settings › Home Screen & Dock offers
        // Automatic to anyone who wants the taller screens filled. A fresh install has no save at all (no schema), so it
        // starts on Automatic rather than on the four rows of a save it never had.
        homeRows = j.optInt("homeRows", if (j.has("schema") && j.optInt("schema", 1) in 1 until MORE_ROWS_SCHEMA) BASE_APP_ROWS else 0)
            .takeIf { it == BASE_APP_ROWS } ?: 0,
        homeFitCompact = j.optInt("homeFitCompact", 0).takeIf { it in BASE_APP_ROWS..MAX_APP_ROWS } ?: 0,
        homeFitExpanded = j.optInt("homeFitExpanded", 0).takeIf { it in BASE_APP_ROWS..MAX_APP_ROWS } ?: 0,
        homeFitUpright = j.optInt("homeFitUpright", 0).takeIf { it in BASE_APP_ROWS..MAX_APP_ROWS } ?: 0,
        simple = j.optJSONObject("simple")?.let(SimpleSetup::fromJson))
        .let { st ->
            val saved = j.optJSONArray("installedTweaks")
            when {
                saved != null -> st.copy(installedTweaks = (0 until saved.length()).mapNotNull { saved.optString(it).takeIf(String::isNotBlank) }.toSet())
                // Updating from before the Tweak Library: every tweak that's on counts as installed, so nothing changes.
                legacyRaw != null -> st.copy(installedTweaks = TweakFeatures.filter { it.get(st) || it.id in st.featureScopes }.mapTo(mutableSetOf()) { it.id })
                // A new install starts clean: tweaks are added from the Tweak Library when wanted.
                else -> st.copy(installedTweaks = emptySet(), appPanels = false, dockMagnify = false, notificationAppRow = false,
                    tintNotifications = false, tintMedia = false)
            }
        }
        // The fold animation was built in before it became Duet, and on by default. A save from before Duet keeps it
        // exactly as it was: installed when it was on.
        .let { st -> if (!j.has("duet") && st.foldEffect) st.copy(installedTweaks = st.installedTweaks + DUET_ID) else st }
}

/** How strongly glass takes the wallpaper color: none when tinting is off; half the slider is the original .28. */
val LauncherState.glassTintAmount: Float get() = if (tintedGlass) .56f * glassTint else 0f

/** Reduce Transparency: nearly solid widgets, Side Bar and dock, with a clearer edge (the saved values stay as they are). */
/**
 * Choosing an effect also remembers it, unless it's None, so Flipbook's switch has something to bring back. Choosing a
 * built-in one sets aside any packaged effect; choosing None keeps it, so turning Flipbook back on returns to it.
 */
internal fun LauncherState.withPageEffect(value: PageEffect): LauncherState =
    copy(pageEffect = value, lastPageEffect = if (value == PageEffect.NONE) lastPageEffect else value,
        packagedEffectId = if (value == PageEffect.NONE) packagedEffectId else null)

/** Chooses an installed packaged effect; also turns effects on if they were off. Unknown ids change nothing. */
internal fun LauncherState.withPackagedEffect(id: String): LauncherState =
    if (packagedEffects.none { it.id == id }) this
    else copy(packagedEffectId = id, pageEffect = if (pageEffect == PageEffect.NONE) lastPageEffect else pageEffect)

/** A package with an effect was removed: drop it, and if it was the chosen one, fall back to the built-in choice. */
internal fun LauncherState.withoutPackagedEffect(id: String): LauncherState =
    copy(packagedEffects = packagedEffects.filterNot { it.id == id }, packagedEffectId = packagedEffectId?.takeIf { it != id },
        oscillationOk = oscillationOk - id)

/** The packaged effect Home is drawing: none while effects are off, and none once its package has gone. */
internal val LauncherState.activePackagedEffect: PackagedPageEffect?
    get() = if (pageEffect == PageEffect.NONE) null else packagedEffects.firstOrNull { it.id == packagedEffectId }

/** How much of an effect Flipbook shows, from its strength setting: 1 is the effect as it was made. */
internal fun pageEffectStrength(options: Map<String, Map<String, String>>): Float = TweakOptions.value(options, "pageEffects", "strength").toFloat() / 100f

/**
 * What Home draws: nothing when effects are off, else the chosen packaged effect if it's still installed, else the
 * built-in; at Flipbook's strength. A packaged effect whose curves oscillate is drawn as written only if the person
 * turned it on after the warning, for these same curves; until then its curves are held one way.
 */
internal fun LauncherState.pageEffectSpec(): PageEffectSpec? {
    if (pageEffect == PageEffect.NONE) return null
    val packaged = activePackagedEffect
    val spec = if (packaged == null) pageEffect.spec else packagedEffectSpec(packaged)
    return spec?.atStrength(pageEffectStrength(tweakOptions))
}

/** [effect] as Home and its Flipbook preview draw it: as written once allowed after the warning, else held one way. */
internal fun LauncherState.packagedEffectSpec(effect: PackagedPageEffect): PageEffectSpec =
    if (oscillationConfirmed(effect)) effect.spec.withCurvesAsWritten() else effect.spec

/** Whether [effect] oscillates and the person turned it on anyway, for the curves it has now. */
internal fun LauncherState.oscillationConfirmed(effect: PackagedPageEffect): Boolean =
    effect.spec.canOscillate && oscillationOk[effect.id] == effect.spec.curvesFingerprint()

/** Records that the person turned on [id] knowing it may pulse or flash, for its curves as they are now. */
internal fun LauncherState.withOscillationOk(id: String): LauncherState {
    val effect = packagedEffects.firstOrNull { it.id == id } ?: return this
    return copy(oscillationOk = oscillationOk + (id to effect.spec.curvesFingerprint()))
}

/** Flipbook's switch: on brings back the last effect chosen, off is the flat swipe. */
internal fun LauncherState.withPageEffectOn(on: Boolean): LauncherState =
    copy(pageEffect = if (on) lastPageEffect else PageEffect.NONE)

/** The tweak [id] with its own settings as they came: its options, the screens it runs on, and Duet's look or Flipbook's effect. On or off stays. */
internal fun LauncherState.withTweakReset(id: String): LauncherState {
    val reset = withTweakSettingsCleared(id)
    return when (id) {
        DUET_ID -> reset.withDuetLookReset()
        "pageEffects" -> reset.withPageEffectChoiceReset().withPageEffectOn(pageEffect != PageEffect.NONE)
        else -> reset
    }
}

// One LauncherState copy each, kept out of line in app/proguard-rules.pro: together in one method they needed 325
// registers (over 256, where R8 has written broken moves; tools/check-dex-registers.py).
internal fun LauncherState.withTweakSettingsCleared(id: String): LauncherState = copy(featureScopes = featureScopes - id, tweakOptions = tweakOptions - id)
internal fun LauncherState.withDuetLookReset(): LauncherState = copy(duet = com.mccal.folio.duet.DuetOptions(), foldIntensity = 1f, foldSnapshot = false)
internal fun LauncherState.withPageEffectChoiceReset(): LauncherState = copy(lastPageEffect = PageEffect.CUBE, packagedEffectId = null)

fun LauncherState.withSolidGlass(): LauncherState =
    copy(widgetGlass = maxOf(widgetGlass, .9f), glassOutline = maxOf(glassOutline, .45f), statusStyle = statusStyle.copy(railGlass = maxOf(statusStyle.railGlass, .9f)))

/**
 * Android counts changes to installed themes and overlays (Samsung's Theme Park among them) in the configuration's
 * assets sequence. It isn't public API, but the configuration prints it as "as.N", so a theme that swaps icons without
 * a package change still clears the icon cache, while folding and rotating don't. 0 when it isn't there.
 */
internal fun assetsSequence(configuration: String): Int =
    Regex("""\bas\.(\d+)""").find(configuration)?.groupValues?.get(1)?.toIntOrNull() ?: 0
