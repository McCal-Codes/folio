package com.mccal.folio

import android.content.Context
import com.mccal.folio.market.MarketFeature

/**
 * A feature that is built, shipped in every APK, and not open to everyone yet.
 *
 * Folio has one trunk and one build ([docs/adr/0007-release-trains.md]): a feature that is not ready for everyone is
 * held back by a gate rather than by a branch, so a supporter with the `beta` scope sees it the day it merges, and
 * opening the gate is what shipping it means. That is the promise `BetaCodes.SCOPE_BETA` has always made: "new
 * features a release or two early".
 *
 * A gate is not a secret. Folio is open source, so anyone can build the app and see everything; this only decides
 * what the official build shows.
 *
 * **Gate at the entry point, not only in the UI.** Hidden work that still polls a sensor or refreshes a source costs
 * every phone battery to do nothing. Ask [isOpen] where the work starts.
 *
 * Adding one: a key, the day it was gated, the release it should open in, and where "open to everyone" is decided.
 * `FeatureGateTest` fails once that release arrives and the gate is still closed, so a finished feature cannot sit
 * hidden and forgotten, which is the one real cost of working this way.
 */
internal enum class FeatureGate(
    val key: String,
    /** When this feature was first held back, `YYYY-MM-DD`, so a gate's age is visible rather than guessed. */
    val closedSince: String,
    /** The release it should open in. [FeatureGateTest] fails when that release arrives and it is still closed. */
    val opensIn: String,
    private val openToEveryone: () -> Boolean,
    /** True while even supporters are kept out: only Folio Dev sees it. For an experiment that is not fit to hand anyone yet. */
    val devOnly: Boolean = false,
) {
    /**
     * The Market. Supporters and Folio Dev have had it since 0.6.6; everyone gets it in 0.7.0, when
     * [MarketFeature.RELEASED] becomes true. Every theme and tweak it hands out is already in Settings, so nobody on
     * the stable release is missing a feature while this is shut.
     */
    MARKET("market", closedSince = "2026-09-19", opensIn = "0.7.0", { MarketFeature.RELEASED }),

    /**
     * Clearing an app's badge when you open it. Built for 0.6.7 so supporters can say whether it reads as helpful or
     * as Folio hiding something; everyone gets it in 0.6.8. Flip [OPEN_IN_0_6_8] to true to open it.
     */
    BADGES_WHEN_OPENED("badgesWhenOpened", closedSince = "2026-09-23", opensIn = "0.6.8", { OPEN_IN_0_6_8 }),

    /**
     * StandBy while the phone charges, rather than only when it is stood up half folded. Charging behaviour is the
     * kind of thing that needs real phones overnight, which is what the beta is for.
     */
    STANDBY_CHARGING("standbyCharging", closedSince = "2026-09-23", opensIn = "0.6.8", { OPEN_IN_0_6_8 }),

    /**
     * Page Effects: 3D turns on the Home page swipe ([PageEffect]). Off by default and gated on top of that, because
     * Home's swipe is the one journey Folio already loses on at 120 Hz, and no amount of care in a layer block
     * changes the fact that this asks the GPU for more on exactly that frame. The beta is what decides whether both
     * effects are smooth enough to keep, and on which screens.
     */
    PAGE_EFFECTS("pageEffects", closedSince = "2026-09-24", opensIn = "0.6.8", { OPEN_IN_0_6_8 }),

    /**
     * Focus triggers: a Focus that turns on by itself when the phone is unfolded, charging or has headphones
     * connected. It listens for the phone's folding, power and audio devices, which is the kind of thing that needs
     * real phones for a few days before everyone gets it, so supporters have it in the 0.6.9 betas. Flip
     * [OPEN_IN_0_6_9] to true in the 0.6.9 release.
     */
    FOCUS_TRIGGERS("focusTriggers", closedSince = "2026-10-04", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * A grabber under the Side Bar dock in edit mode, to drag it up or down instead of using the Dock Height slider
     * (#21). It sits in the middle of Home's edit gestures, so supporters try it on real phones first.
     */
    DOCK_GRABBERS("dockGrabbers", closedSince = "2026-10-04", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * Packages from a source update by themselves in the background (M1): the daily refresh stages a checked update
     * and it goes in through the running app. Supporters and Folio Dev first, because it changes what is on Home
     * without the person tapping anything.
     */
    MARKET_AUTO_UPDATE("marketAutoUpdate", closedSince = "2026-10-04", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * Nothing as a choice for the strip above the dock, beside the Search button and the page dots. It changes what
     * Home looks like at rest, so supporters try it first; Stronger rings is not gated, because it is off until asked.
     */
    HOME_STRIP_NOTHING("homeStripNothing", closedSince = "2026-10-05", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * Folders you can shape: resize by the corner, drop an app on another to make a folder, drag to reorder inside
     * an open folder or out past its edge, and Sort A to Z. Gesture work like this wants real hands on real Folds
     * (the open folder is its own window, which is where the last three bugs were), so the beta gets it first.
     */
    FOLDER_EDITING("folderEditing", closedSince = "2026-10-06", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * Making the Big Clock your own: Customize (Looks, color, Fine tune) and Place Freely. A clock nobody customizes
     * and nobody places is drawn exactly as before, so the only thing this holds back is the two menu rows.
     */
    CLOCK_CUSTOMIZE("clockCustomize", closedSince = "2026-10-06", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * A widget at the top of Home fills exactly two app rows, so every row has one pitch and the dock lines up with the
     * rows on a page with a widget and on one without (issue #13). It changes how every stacked layout looks and
     * retires Widget Size, so supporters try it first; opening the gate is what shipping it means.
     */
    WIDGETS_FILL_ROWS("widgetsFillRows", closedSince = "2026-10-06", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * Icon Actions: a swipe up, a swipe down or a double tap on a Home icon runs an action you chose. It sits on the
     * touch path every icon shares, and a double tap makes that icon's tap wait a moment, so supporters try it on real
     * phones first. Flip [OPEN_IN_0_7_0] to true in the 0.7.0 release.
     */
    ICON_ACTIONS("iconActions", closedSince = "2026-10-08", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),

    /**
     * The 0.6.9 motion pass: sheets, menus and alerts settle on shared springs ([FolioMotion.Sheet], [FolioMotion.Menu])
     * instead of the numbers each one picked for itself. A small change in feel, so it goes to supporters and Folio
     * Dev first to say whether it reads as smoother. Everyone gets it in 0.6.9: flip [OPEN_IN_0_6_9] to open it.
     */
    MOTION_V2("motionV2", closedSince = "2026-10-08", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * Simple Mode (SimpleMode.kt): a calm Home of a few big labeled apps that a helper sets up. A preview of roadmap
     * 0.7.2 for beta testers who help an older relative. The gate is at the entry point, Settings › Accessibility ›
     * Experience: a phone already in Simple keeps its Simple Home, and its way out, whatever the gate says.
     */
    SIMPLE_MODE("simpleMode", closedSince = "2026-10-12", opensIn = "0.7.2", { OPEN_IN_0_7_2 }),

    /**
     * Settings > General > Storage: how full the phone is, any USB or SD storage that is connected, and shortcuts to
     * Android's own cleanup screens. It only reads sizes and opens system screens, but it needs real phones with real
     * drives before it goes to everyone, so supporters and Folio Dev try it first. Flip [OPEN_IN_0_7_1] to true in
     * the 0.7.1 release.
     */
    STORAGE("storage", closedSince = "2026-10-24", opensIn = "0.7.1", { OPEN_IN_0_7_1 }),

    /**
     * Home closer to the iPhone Duo's measured spacing: on the cover the rows spread out toward the Duo's pitch when the
     * window has free height, and the dock's apps grow from 72% to about 80% of Home's icons on both screens. It moves
     * every icon on the main Home, so supporters and Folio Dev see it in the betas and everyone gets it in 0.6.9: flip
     * [OPEN_IN_0_6_9] to open it.
     */
    DUO_SPACING("duoSpacing", closedSince = "2026-10-24", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * Hinge detents: stops felt at 45, 90 and 135 degrees and a click at flat, in place of the single tick as the Fold passes
     * halfway. They are on by default once the gate opens, so it changes what every fold feels like and supporters and Folio
     * Dev try it first on real hinges. Everyone gets it in 0.7.0: flip [OPEN_IN_0_7_0] to open it.
     */
    HINGE_DETENTS("hingeDetents", closedSince = "2026-10-27", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),

    /**
     * The Music widget (Strip, Card and Poster) in the widget gallery. It adds a new widget to every Home and keeps the
     * island's media reading alive for it, so supporters and Folio Dev try it first on real players; everyone gets it in
     * 0.7.0: flip [OPEN_IN_0_7_0] to open it. A Music widget already on Home (from a layout backup) keeps drawing either way.
     */
    MUSIC_WIDGET("musicWidget", closedSince = "2026-10-27", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),

    /**
     * The Photos widget (a Memories-style card of photos the person picks, with an optional slow slideshow) in the widget
     * gallery. It adds a new widget to every Home, so supporters and Folio Dev try it first; everyone gets it in 0.7.0: flip
     * [OPEN_IN_0_7_0] to open it. One already on Home (from a layout backup) keeps drawing either way.
     */
    PHOTO_WIDGET("photoWidget", closedSince = "2026-11-13", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),

    /**
     * The Search widget (a Finder-style search box on Home, with shortcuts to a few phone settings) in the widget gallery. It
     * adds a new widget to every Home, so supporters and Folio Dev try it first; everyone gets it in 0.7.0: flip
     * [OPEN_IN_0_7_0] to open it. One already on Home (from a layout backup) keeps drawing either way.
     */
    SEARCH_WIDGET("searchWidget", closedSince = "2026-11-15", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),

    /**
     * The Discover widget (a card on Home that lists news headlines from a feed chosen on the card, Google News by default, and opens Discover, the page
     * beside Home or full screen, when tapped) in the widget
     * gallery. It adds a new widget to every Home, so supporters and Folio Dev try it first; everyone gets it in 0.7.0: flip
     * [OPEN_IN_0_7_0] to open it. One already on Home (from a layout backup) keeps drawing either way.
     */
    DISCOVER_WIDGET("discoverWidget", closedSince = "2026-11-24", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),

    /**
     * The Weather widget (today's forecast and the next three days, from Open-Meteo, for the phone's approximate location) in the
     * widget gallery. Weather is free and open source: it is never behind a supporter code. It is [devOnly] only until the owner has
     * tried it on his phones in Folio Dev; then everyone gets it in 0.7.1: flip [OPEN_WEATHER] to open it (that opens it for
     * everyone, supporters included, since an open gate needs no code). One already on Home (from a layout backup) keeps drawing either way.
     * It has its own flag because the rest of 0.7.0 opened in beta 10 before the owner had tried it. It was meant for 0.7.0 and
     * moved to 0.7.1 in the 0.7.0 bump (McCal, 25 Dec 2026), since it had not been tried yet.
     */
    WEATHER_WIDGET("weatherWidget", closedSince = "2026-12-07", opensIn = "0.7.1", { OPEN_WEATHER }, devOnly = true),

    /**
     * Adjust island: pull a handle to make the island wider, nudge it, or fit it to the camera Android reports. A supporter on a
     * smaller minimum width found the pill narrower than the camera area; the automatic fit stays the default.
     */
    ISLAND_ADJUST("islandAdjust", closedSince = "2026-10-27", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * Control Center without repeats: the Media and Connectivity pages show only when the first page cannot hold what they
     * hold (a short window, a big font, many controls), Now Playing is one slim row while nothing plays, and the battery ring
     * stands apart from the page dots. It changes how many pages the strip shows, so supporters and Folio Dev see it first.
     * Everyone gets it in 0.6.9: flip [OPEN_IN_0_6_9] to open it.
     */
    CC_PAGES_DEDUPE("ccPagesDedupe", closedSince = "2026-10-27", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * AirPods battery from the system, the first root extra for AirPods (docs/airpods-root-tier.md): with root tested on the
     * System Bridge page, Folio reads Android's own Bluetooth record of the AirPods' left, right and case battery, on demand
     * only. Its parser was written from AOSP's dump format without a real dump from a Fold, so supporters and Folio Dev try it
     * first and send a report when it reads wrong. Everyone gets it in 0.7.0: flip [OPEN_IN_0_7_0] to open it.
     */
    AIRPODS_ROOT("airpodsRoot", closedSince = "2026-10-27", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),

    /**
     * AirPods battery with no root (docs/airpods-ble.md): with the person's switch on and Nearby devices allowed, a few seconds of
     * filtered Bluetooth scan while an AirPods battery card shows, reading the battery the AirPods broadcast. The decoder was written
     * from published notes without real AirPods, so supporters and Folio Dev try it first. Everyone gets it in 0.7.0: flip
     * [OPEN_IN_0_7_0] to open it.
     */
    AIRPODS_BLE("airpodsBle", closedSince = "2026-10-27", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),

    /**
     * Advanced island: color, corner radius, animation speed, haptics and gestures on their own page. It is a large new
     * surface that reaches into the island's touch code and has not been tried on a device yet, so it is gated by risk
     * apart from Adjust island: supporters and Folio Dev try it in the betas and everyone gets it in 0.7.0: flip
     * [OPEN_IN_0_7_0] to open it. While shut the Settings row and its search entry are hidden and the island is drawn and
     * handled exactly as before, whatever was saved ([IslandStyle.active]).
     */
    ISLAND_ADVANCED("islandAdvanced", closedSince = "2026-10-27", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),

    /**
     * Private While Recording: Home switches to a private view while Folio's screen is recorded or shared. It reads a
     * system callback that Folio has not seen fire on a real recording yet, and it adds a permission, so it is gated by
     * risk: supporters and Folio Dev try it in the betas and everyone gets it in 0.7.0: flip [OPEN_IN_0_7_0] to open it.
     * While shut the Settings card and its search entry are hidden and the saved switch is ignored, so nothing is hidden.
     */
    PRIVATE_RECORDING("privateRecording", closedSince = "2026-10-28", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),

    /**
     * The Control Center editor: every control has a place on a grid and can be moved to any free place and resized from its corner,
     * as in iOS's editor (McCal, 11 Nov 2026; PNL-18 to PNL-20). Supporters and Folio Dev try it in the betas and everyone gets it in
     * 0.7.0: flip [OPEN_IN_0_7_0] to open it. While shut, Control Center keeps its ordered list and ignores any saved places.
     */
    CC_EDITOR("ccEditor", closedSince = "2026-11-11", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),

    /**
     * The Control Center editor on a wide window as two panes: the layout on the left and "Add a Control" as a list with plus buttons docked beside
     * it, the divider on the hinge where there is one (McCal, 22 Nov 2026), instead of a floating card over the panel. Supporters and Folio Dev try it
     * in the betas and everyone gets it in 0.7.0: flip [OPEN_IN_0_7_0] to open it. While shut, the gallery is the sheet or the card as before.
     */
    CC_TWO_PANE("ccTwoPane", closedSince = "2026-11-22", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),

    /**
     * The App Library revamp (McCal, 29 Nov 2026): categories you can change (Change Category in the app menu), a Recently Added
     * tile, small categories folded into Other, and holding a tile's icon for the app menu. Supporters and Folio Dev tried it in the
     * 0.7.0 betas; it opened to everyone on the beta early, in 0.7.0-beta.8 ([OPEN_IN_0_7_0_BETA_8]). While shut the App Library
     * is drawn exactly as before and any saved arrangement ([LibraryOrganization]) is ignored, though kept.
     */
    LIBRARY_REVAMP("libraryRevamp", closedSince = "2026-11-29", opensIn = "0.7.0", { OPEN_IN_0_7_0_BETA_8 }),

    /**
     * The Widgets page as a sheet over a dimmed Home (the Lab's widget-picker-resize option A, McCal, 30 Nov 2026): a grab handle, a half and a
     * full height, centered two thirds of the width on the unfolded screen. Supporters and Folio Dev try it in the betas and everyone gets it in
     * 0.7.0: flip [OPEN_IN_0_7_0] to open it. While shut, the Widgets page fills the screen as before.
     */
    WIDGET_SHEET("widgetSheet", closedSince = "2026-11-30", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),

    /**
     * Moving controls in Control Center: in edit mode, press and hold a control and drag it onto another to put it there, on the same
     * page (the first step toward the free grid in the Lab's control-center-options). Supporters and Folio Dev try it in the betas and
     * everyone gets it in 0.6.9: flip [OPEN_IN_0_6_9] to open it. While shut, edit mode only adds and removes, as before.
     */
    CC_REORDER("ccReorder", closedSince = "2026-10-29", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * A switch between Notification Center and Control Center: two icons in a pill at the top of each, so one panel opens the other without
     * closing and pulling down again (McCal, 29 Oct 2026; Lab: panel-switch-and-expand). Supporters and Folio Dev try it in the betas and
     * everyone gets it in 0.6.9: flip [OPEN_IN_0_6_9] to open it. While shut, neither panel shows it.
     */
    PANEL_SWITCH("panelSwitch", closedSince = "2026-10-29", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * Crackgate: a joke easter egg, a pretend Duo hinge fault drawn over the screen. Closed until it opens in 0.6.9: flip [OPEN_IN_0_6_9]
     * to open it. While shut, nothing draws it and nothing listens for it.
     */
    CRACKGATE("crackgate", closedSince = "2026-10-30", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * The deeper Control Center settings: switches for the Media and Connectivity pages, Open on, haptic ticks on the sliders,
     * Close after a toggle, an Auto chip on the brightness slider, an Edit controls row and Reset Control Center (with Undo), in
     * short cards. Until it opens the page is as it was and every one of these behaves as before, so supporters and Folio Dev
     * see it first. Everyone gets it in 0.6.9: flip [OPEN_IN_0_6_9] to open it.
     */
    CC_SETTINGS_V2("ccSettingsV2", closedSince = "2026-10-27", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * The Apple-style wallpaper flow: tapping a piece of art opens a full-screen preview on a drawn Home with Cancel and Set at the
     * bottom, and only Set writes (McCal, 30 Oct 2026; Lab: wallpaper-apple). Supporters and Folio Dev try it in the betas and everyone
     * gets it in 0.6.9: flip [OPEN_IN_0_6_9] to open it. While shut, a tap only stages the art and Set sits under the page preview.
     */
    WALLPAPER_PREVIEW("wallpaperPreview", closedSince = "2026-10-30", opensIn = "0.6.9", { OPEN_IN_0_6_9 }),

    /**
     * Notification Center's preview pane: on a window 700 dp wide or more with the Full screen layout, the list sits on the left and the
     * notification you tap opens beside it with its whole text and its actions, like iPad Mail (McCal, 29 Oct 2026, option 1; Lab:
     * wide-panels-live). Supporters and Folio Dev try it in the 0.7.0 betas and everyone gets it in 0.7.0: flip [OPEN_IN_0_7_0] to open
     * it. While shut, a wide window keeps the big clock beside the list, as before.
     */
    NC_PREVIEW_PANE("ncPreviewPane", closedSince = "2026-11-02", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),

    /**
     * iPhone Duo's unfolded pane spacing: on the open screen the left page sits closer to the right one when the phone is flat, so the
     * two halves read as one Home rather than two islands with a wide gap down the middle, and when the hinge is partly folded it
     * springs back to the middle of its own half to clear the crease (McCal, 2 Nov 2026). Supporters and Folio Dev try it in the 0.7.0
     * betas and everyone gets it in 0.7.0: flip [OPEN_IN_0_7_0] to open it. While shut, the left page stays centered in its half.
     */
    DUO_PANE_GAP("duoPaneGap", closedSince = "2026-11-02", opensIn = "0.7.0", { OPEN_IN_0_7_0 }),

    /**
     * StandBy 2: posture-aware layouts (book, tabletop, tent, landscape, portrait) and the StandBy 2 tweak options
     * (clock look, player card, Up Next, timers, notification colors, night mode). Supporters and Folio Dev tried it in
     * the betas; it opened to everyone on the beta early, in 0.7.0-beta.8 ([OPEN_IN_0_7_0_BETA_8]). While shut the tweak is
     * hidden from the Tweak Library and [resolveStandByConfig] returns 0.6.9's exact defaults.
     */
    STANDBY_2("standby2", closedSince = "2026-11-02", opensIn = "0.7.0", { OPEN_IN_0_7_0_BETA_8 }),

    /**
     * Dual-screen fold (DualScreenFold.kt): an experiment on the Duet page, off until switched on. Its first form lit the cover with a
     * preview while the open screen folded; on a Fold8 Android ended that preview at close and left the cover black for 0.3 to 0.4 s
     * (measured 1 Dec 2026), so it was held to Folio Dev. From 2 Dec 2026 it moves Home itself onto the cover as the fold begins, the
     * state a real close leaves untouched, and supporters on the beta can turn it on (McCal, 2 Dec 2026), with each fold's timings in
     * their bug reports ([FoldLog]). It waits a release longer than the rest: flip [OPEN_IN_0_7_1] to open it to everyone. While
     * shut, or with its switch off, nothing asks for the cover and the fold plays as before.
     */
    DUAL_SCREEN_FOLD("dualScreenFold", closedSince = "2026-12-01", opensIn = "0.7.1", { OPEN_IN_0_7_1 }),

    /**
     * Root tools (McCal, 29 Dec 2026): the root hinge, AirPods battery with root and the root settings grant become one built-in
     * tweak ([ROOT_TOOLS_ID]). While shut, Folio behaves as before: those three work from System Bridge with no tweak. Once open,
     * they run only while Root tools is installed ([RootTools.active]); people already using one get it installed for them
     * ([withRootToolsMigrated]). Supporters and Folio Dev try it first; flip [OPEN_IN_0_7_1] to open it to everyone.
     */
    ROOT_TOOLS("rootTools", closedSince = "2026-12-29", opensIn = "0.7.1", { OPEN_IN_0_7_1 });

    /** True once the feature ships to everyone and the gate stops mattering. */
    val open: Boolean get() = openToEveryone()

    /**
     * Whether this phone sees the feature: everyone once it has shipped, Folio Dev always so it can be tested beside
     * the signed release, and a supporter whose code carries the `beta` scope with early access still switched on,
     * unless the gate is [devOnly].
     */
    fun isOpen(context: Context): Boolean = opensFor(open, MarketFeature.isDevBuild(context.packageName), devOnly) {
        runCatching { Supporter.has(context, BetaCodes.SCOPE_BETA) }.getOrDefault(false)
    }

    companion object {
        /** The rule behind [isOpen], apart from the phone so it can be tested plainly. A supporter is asked about only when it matters. */
        internal fun opensFor(open: Boolean, devBuild: Boolean, devOnly: Boolean, supporter: () -> Boolean): Boolean =
            open || devBuild || (!devOnly && supporter())

        /**
         * The features built during 0.6.7 for supporters to try, which open to everyone in 0.6.8. One flag rather than
         * one per feature, because they open together: `FeatureGateTest` fails at 0.6.8 while this is still false.
         */
        private const val OPEN_IN_0_6_8 = true

        /** The features built during 0.6.9 for supporters to try first, which open together in the 0.6.9 release. They are open for the last beta and the stable. */
        private const val OPEN_IN_0_6_9 = true

        /**
         * The features built during 0.7.0 for supporters to try first. They open together in 0.7.0-beta.10, the release
         * candidate (McCal, 14 Dec 2026), so the candidate is the stable in everything but its version number (REL-4b).
         */
        private const val OPEN_IN_0_7_0 = true

        /** The Weather widget, Folio Dev only until the owner has tried it; see [WEATHER_WIDGET]. */
        private const val OPEN_WEATHER = false

        /**
         * The 0.7.0 features opened to everyone one beta early, in 0.7.0-beta.8 (McCal, 4 Dec 2026): StandBy 2, so its Market
         * package can be installed without a supporter code, and the App Library revamp. The rest still wait on [OPEN_IN_0_7_0].
         */
        private const val OPEN_IN_0_7_0_BETA_8 = true

        /** The features previewed for supporters ahead of 0.7.2, which open together in the 0.7.2 release. */
        private const val OPEN_IN_0_7_2 = false

        /** The features built during 0.7.1 for supporters to try first, which open together in the 0.7.1 release. */
        private const val OPEN_IN_0_7_1 = false

        /** Every gate still shut, for the check that says how long each has been waiting. */
        fun closed(): List<FeatureGate> = entries.filterNot { it.open }
    }
}

/**
 * Whether [gate] is open for this phone, kept up to date while the screen is up. A gate can change under a screen that stays composed (a supporter
 * code redeemed or the Early access switch flipped in Settings, with Home behind it), and asking once per composition left Home showing the old
 * answer until the activity was recreated. It asks again when the supporter preferences change, which is when the answer can.
 */
@androidx.compose.runtime.Composable
internal fun rememberGateOpen(gate: FeatureGate): Boolean = rememberSupporterFlag(gate) { gate.isOpen(it) }

/** [compute] of the context, asked again whenever the supporter preferences change; [key] says which question this is. */
@androidx.compose.runtime.Composable
internal fun rememberSupporterFlag(key: Any, compute: (Context) -> Boolean): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    val value = androidx.compose.runtime.remember(context, key) { androidx.compose.runtime.mutableStateOf(compute(context)) }
    androidx.compose.runtime.DisposableEffect(context, key) {
        value.value = compute(context) // a change between composing and this effect starting
        val stop = Supporter.watch(context) { value.value = compute(context) }
        onDispose(stop)
    }
    return value.value
}
