package com.mccal.folio.market

/**
 * How Featured looks. McCal's call (2026-09-17): the carousel is the default, and the introduction offers both.
 *
 * The words for each one live with the screens that draw them, so they can be translated; this is the choice, not
 * its label.
 */
enum class FeaturedStyle(val id: String) {
    CAROUSEL("carousel"),
    CALM("calm");

    companion object {
        fun from(id: String?) = entries.firstOrNull { it.id == id } ?: CAROUSEL
    }
}

/**
 * How the whole Market is drawn (0.7.0 beta 9). One set of screens over one set of data, styled four ways: [CLASSIC] is
 * the Market as it was before the choice existed, and stays the default; the others change shapes, type, spacing and a few
 * layouts (cards or rows, the banner carousel, the package page's header), never what a screen offers or does.
 *
 * Like [FeaturedStyle], this is the choice, not its words: those live with the screens, where they can be translated.
 */
enum class MarketLook(val id: String) {
    CLASSIC("classic"),
    SILEO("sileo"),
    IOS("ios"),
    MATERIAL("material");

    companion object {
        /** Anything unknown, including a look from a newer Folio, reads as [CLASSIC]: the Market as it always was. */
        fun from(id: String?) = entries.firstOrNull { it.id == id } ?: CLASSIC
    }
}

/**
 * The Market's own settings, kept with the rest of its data rather than in the launcher's state: they only matter
 * inside the store, and they shouldn't travel in a Home layout backup.
 */
class MarketPrefs(private val store: KeyValueStore) {
    var featuredStyle: FeaturedStyle
        get() = FeaturedStyle.from(store.get(FEATURED_STYLE))
        set(value) { store.set(FEATURED_STYLE, value.id) }

    /**
     * How the Market looks ([MarketLook]). Classic is stored as nothing at all, so a phone that never chose has exactly
     * the store it had, and choosing Classic again leaves no trace. Kept on this phone only, like the other Market settings.
     */
    var look: MarketLook
        get() = MarketLook.from(store.get(LOOK))
        set(value) { store.set(LOOK, value.id.takeUnless { value == MarketLook.CLASSIC }) }

    /**
     * Whether a package or source page takes the whole window on a big screen, as the App Store does on an iPad, instead
     * of opening beside the list. Off by default, and a narrow screen does this either way.
     */
    var fullScreenPages: Boolean
        get() = store.get(FULL_SCREEN_PAGES) == "1"
        set(value) { store.set(FULL_SCREEN_PAGES, if (value) "1" else null) }

    /**
     * Whether Folio checks the sources you added in the background. Off until someone turns it on, by the switch or by
     * answering the first-use question ([updatesQuestionSeen]): nothing goes online by itself. It only ever asks sources
     * you added, at most once a day, and waits for Wi-Fi ([refreshOnWifiOnly]).
     */
    var backgroundRefresh: Boolean
        get() = store.get(BACKGROUND_REFRESH) == "1"
        set(value) { store.set(BACKGROUND_REFRESH, if (value) "1" else null) }

    /** Whether a background refresh waits for an unmetered network. On by default, so it never spends mobile data. */
    var refreshOnWifiOnly: Boolean
        get() = store.get(WIFI_ONLY) != "0"
        set(value) { store.set(WIFI_ONLY, if (value) null else "0") }

    /**
     * Whether Folio installs an app itself, rather than sending you to Play, F-Droid or Obtainium.
     *
     * Off by default, and only ever for a source whose key ships inside Folio - see `MarketApkInstall` for why
     * that line is where it is. Android shows its own install screen for a first install; an update to an app
     * Folio installed itself, signed by the same key, may go in without one (`MarketAppUpdate`).
     */
    var installApps: Boolean
        get() = store.get(INSTALL_APPS) == "1"
        set(value) { store.set(INSTALL_APPS, if (value) "1" else null) }

    /**
     * Whether packages you installed from a source update in the background: the daily refresh downloads and checks a
     * newer version, and it goes in when Folio is running (or at its next start). Off until someone turns it on, and
     * the first-use question never turns it on; off means nothing is downloaded for you and an update waits for you to
     * tap it.
     */
    var autoUpdatePackages: Boolean
        get() = store.get(AUTO_UPDATE_PACKAGES) == "1"
        set(value) { store.set(AUTO_UPDATE_PACKAGES, if (value) "1" else null) }

    /** Packages the person turned automatic updates off for, one id per line. The global switch ([autoUpdatePackages]) is checked first. */
    private var autoUpdateOff: Set<String>
        get() = store.get(AUTO_UPDATE_OFF)?.split('\n')?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
        set(value) { store.set(AUTO_UPDATE_OFF, value.takeIf { it.isNotEmpty() }?.joinToString("\n")) }

    /** Whether [id] updates itself: the global switch is on and this package has not been turned off. */
    fun autoUpdateFor(id: String): Boolean = autoUpdatePackages && id !in autoUpdateOff

    /** Whether this package has been turned off on its own page, whatever the global switch says. */
    fun autoUpdateTurnedOff(id: String): Boolean = id in autoUpdateOff

    fun setAutoUpdateFor(id: String, on: Boolean) { autoUpdateOff = if (on) autoUpdateOff - id else autoUpdateOff + id }

    /**
     * Whether Folio tells you when a refresh finds newer versions of what you installed. Off by default, and only
     * meaningful while [backgroundRefresh] is on: nothing is found in the background otherwise.
     */
    var notifyUpdates: Boolean
        get() = store.get(NOTIFY_UPDATES) == "1"
        set(value) { store.set(NOTIFY_UPDATES, if (value) "1" else null) }

    /**
     * Whether the one first-use question ("Keep your packages up to date?") has been answered, either way. Once it has,
     * Folio never asks again; the switches in Market settings are how to change it.
     */
    var updatesQuestionSeen: Boolean
        get() = store.get(UPDATES_QUESTION_SEEN) == "1"
        set(value) { store.set(UPDATES_QUESTION_SEEN, if (value) "1" else null) }

    /** Versions the person undid after an automatic update ("id@version"), which are never installed by themselves again. */
    var skippedUpdates: Set<String>
        get() = store.get(SKIPPED_UPDATES)?.split('\n')?.filter { it.isNotEmpty() }?.toSet().orEmpty()
        set(value) { store.set(SKIPPED_UPDATES, value.takeIf { it.isNotEmpty() }?.joinToString("\n")) }

    /**
     * Packages whose updates the person ignores, as `apt-mark hold` does: never listed under Updates, queued by Update
     * All, announced or put on by themselves, until the switch on the package's page is turned off again. Removing the
     * package forgets its hold. Kept on this phone only: a layout backup doesn't carry it.
     */
    var heldUpdates: Set<String>
        get() = store.get(HELD_UPDATES)?.split('\n')?.filter { it.isNotEmpty() }?.toSet().orEmpty()
        private set(value) { store.set(HELD_UPDATES, value.takeIf { it.isNotEmpty() }?.sorted()?.joinToString("\n")) }

    fun isHeld(id: String): Boolean = id in heldUpdates

    fun setHeld(id: String, held: Boolean) { heldUpdates = if (held) heldUpdates + id else heldUpdates - id }

    /** Forgets the hold on every package not in [installedIds]: a package removed and got again starts without one. */
    fun dropHoldsExcept(installedIds: Set<String>) {
        val held = heldUpdates
        if (held.any { it !in installedIds }) heldUpdates = held intersect installedIds
    }

    /**
     * Packages whose `~beta` versions the person asked for ("Get betas" on the package's page), one id per line. Off for
     * every package until it is turned on, so a phone that never chose is offered exactly what it was. Only ever stops
     * or allows offers: turning it off never moves a package to an older version. Kept on this phone only.
     */
    private var betaOn: Set<String>
        get() = store.get(BETAS)?.split('\n')?.filter { it.isNotEmpty() }?.toSet().orEmpty()
        set(value) { store.set(BETAS, value.takeIf { it.isNotEmpty() }?.sorted()?.joinToString("\n")) }

    fun betasFor(id: String): Boolean = id in betaOn

    fun setBetasFor(id: String, on: Boolean) { betaOn = if (on) betaOn + id else betaOn - id }

    /** Forgets the beta choice of every package not in [installedIds]: a package removed and got again starts without one. */
    fun dropBetasExcept(installedIds: Set<String>) {
        val on = betaOn
        if (on.any { it !in installedIds }) betaOn = on intersect installedIds
    }

    /**
     * The newest version each package was gone back from ("id@version", one per line). Nothing at or below it is
     * offered or installed by itself again; only a newer version is.
     */
    private var wentBack: Map<String, DebVersion>
        get() = store.get(WENT_BACK)?.split('\n')?.mapNotNull { line ->
            val at = line.lastIndexOf('@')
            if (at <= 0) null else DebVersion.parse(line.substring(at + 1))?.let { line.substring(0, at) to it }
        }?.toMap().orEmpty()
        set(value) { store.set(WENT_BACK, value.takeIf { it.isNotEmpty() }?.toSortedMap()?.map { (id, v) -> "$id@${v.text}" }?.joinToString("\n")) }

    fun wentBackFrom(id: String): DebVersion? = wentBack[id]

    /** Notes that the person went back from [version] of [id]; an older note never replaces a newer one. */
    fun setWentBackFrom(id: String, version: DebVersion) {
        val now = wentBack
        if (now[id].let { it == null || version > it }) wentBack = now + (id to version)
    }

    /** What the last update notice listed, so the same updates are never announced twice. */
    var lastNotifiedUpdates: String?
        get() = store.get(LAST_NOTIFIED)
        set(value) { store.set(LAST_NOTIFIED, value) }

    /** The introduction is shown once, after updating to 0.7.0, and again if the user asks for it in Settings. */
    var introductionSeen: Boolean
        get() = store.get(INTRO_SEEN) == "1"
        set(value) { store.set(INTRO_SEEN, if (value) "1" else null) }

    /**
     * Whether the four-card package guide (what a package is, sources, Get and Undo, and a page for iOS users) has been
     * finished or skipped. Kept apart from [introductionSeen] so people who saw the older two-step welcome still get
     * the cards once, without being asked about Featured again.
     */
    var packageGuideSeen: Boolean
        get() = store.get(PACKAGE_GUIDE_SEEN) == "1"
        set(value) { store.set(PACKAGE_GUIDE_SEEN, if (value) "1" else null) }

    /**
     * Whether Folio has already offered Keyd's source to everyone (see [Source.Kind.RECOMMENDED]). Set once, even when the
     * source was there already, so forgetting it is final: Folio never adds it a second time.
     */
    var keydSourceOffered: Boolean
        get() = store.get(KEYD_OFFERED) == "1"
        set(value) { store.set(KEYD_OFFERED, if (value) "1" else null) }

    /**
     * Whether Folio has already added its own tweaks source (Folio Community Tweaks) for this person, the same way as
     * [keydSourceOffered]: once, so a person who removes it from Sources never gets it back.
     */
    var firstPartySourceOffered: Boolean
        get() = store.get(FIRST_PARTY_OFFERED) == "1"
        set(value) { store.set(FIRST_PARTY_OFFERED, if (value) "1" else null) }

    private companion object {
        const val KEYD_OFFERED = "market:keyd-source-offered"
        const val FIRST_PARTY_OFFERED = "market:first-party-source-offered"
        const val FEATURED_STYLE = "market:featured-style"
        const val LOOK = "market:look"
        const val FULL_SCREEN_PAGES = "market:full-screen-pages"
        const val INTRO_SEEN = "market:intro-seen"
        const val PACKAGE_GUIDE_SEEN = "market:package-guide-seen"
        const val BACKGROUND_REFRESH = "market:background-refresh"
        const val NOTIFY_UPDATES = "market:notify-updates"
        const val SKIPPED_UPDATES = "market:skipped-updates"
        const val HELD_UPDATES = "market:held-updates"
        const val BETAS = "market:betas"
        const val WENT_BACK = "market:went-back"
        const val AUTO_UPDATE_PACKAGES = "market:auto-update-packages"
        const val AUTO_UPDATE_OFF = "market:auto-update-off"
        const val UPDATES_QUESTION_SEEN = "market:updates-question-seen"
        const val LAST_NOTIFIED = "market:last-notified-updates"
        const val WIFI_ONLY = "market:wifi-only"
        const val INSTALL_APPS = "market:install-apps"
    }
}
